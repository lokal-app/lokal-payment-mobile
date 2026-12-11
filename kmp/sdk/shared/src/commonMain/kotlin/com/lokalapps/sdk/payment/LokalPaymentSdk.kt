package com.lokalapps.sdk.payment

import com.lokalapps.sdk.payment.json.lenientJson
import com.lokalapps.sdk.payment.model.AvailableGateway
import com.lokalapps.sdk.payment.model.GatewayCapability
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.GatewayReadiness
import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.PaymentOrder
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.payment.model.UnavailableGateway
import com.lokalapps.sdk.payment.model.InvalidPaymentOrderJsonException
import com.lokalapps.sdk.payment.model.describeForLog
import com.lokalapps.sdk.payment.model.toPaymentOrder
import com.lokalapps.sdk.payment.upi.UpiApp
import com.lokalapps.sdk.payment.upi.detectInstalledUpiApps
import com.lokalapps.sdk.core.logging.Log
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Entry point for the shared Lokal Payment SDK.
 *
 * The host calls its own backend to create an order, then hands that
 * response's JSON to [pay] — always the same call, regardless of which
 * gateway the backend picked. [pay] reads the order's `gateway_checkout`
 * and routes to whichever [PaymentGatewayHandler] is currently registered
 * for it. There's no list to build: each gateway module's singleton handler
 * registers itself at app startup (see [PaymentGatewayHandler]'s kdoc for
 * the per-platform bootstrap), so LokalPaymentSdk only ever knows about the
 * gateway modules the host actually included. Registration is app-lifetime;
 * there is no unregister.
 */
@OptIn(ExperimentalAtomicApi::class, ExperimentalUuidApi::class)
object LokalPaymentSdk {

    private const val FLOW_COMPLETED_WITHOUT_RESULT = "gateway_flow_completed_without_result"
    private const val INVALID_PAYMENT_ORDER = "invalid_payment_order"
    private const val DEFAULT_PRESENTED_DELAY_MS = 500L

    private val handlers = AtomicReference<Map<PaymentGateway, PaymentGatewayHandler>>(emptyMap())
    private val unavailable = AtomicReference<Map<PaymentGateway, UnavailableGateway>>(emptyMap())

    private val paymentScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutablePaymentEvents = MutableSharedFlow<LokalPaymentEvent>()

    /**
     * SDK-wide stream of payment lifecycle and result events. Hosts must start
     * collecting before calling [pay]. Events are not replayed to late collectors.
     */
    val paymentEvents: SharedFlow<LokalPaymentEvent> = mutablePaymentEvents.asSharedFlow()

    /**
     * Called from a gateway singleton's own `init` block — not something a
     * host normally calls directly. Handlers are singletons, so calling it
     * again for the same gateway is a harmless no-op. Every gateway module
     * registers at startup with zero host code (Android: an AndroidX App
     * Startup `Initializer` run synchronously before `Application.onCreate()`;
     * iOS: `@EagerInitialization`), so this always runs before any host code,
     * regardless of whether the gateway needs further host-supplied setup
     * (e.g. Juspay's `JuspaySdk.configure(...)`) before [pay] actually works.
     */
    @PaymentModuleApi
    fun register(handler: PaymentGatewayHandler) {
        updateMap(handlers) { it + (handler.gateway to handler) }
    }

    /**
     * Called from a gateway module's own eager startup hook when that
     * module is compiled into the build but structurally can't work on this
     * platform (e.g. Razorpay Custom UI on iOS) — not something a host
     * normally calls directly. [metadata] is still the calling module's own
     * build info, same as a registered handler's [PaymentGatewayHandler.metadata].
     */
    @PaymentModuleApi
    fun registerUnavailable(gateway: PaymentGateway, reasonCode: String, reasonMessage: String, metadata: GatewayMetadata) {
        updateMap(unavailable) {
            it + (gateway to UnavailableGateway(gateway, reasonCode, reasonMessage, metadata))
        }
    }

    /**
     * Snapshot of every gateway a host can query at runtime: [available]
     * lists gateways that are registered and report themselves ready to pay
     * right now (see [PaymentGatewayHandler.readiness]), with each gateway's
     * own build metadata; [unavailable] lists both gateways whose module is
     * compiled into this build but structurally can't work here (e.g.
     * Razorpay Custom UI on iOS) and gateways that are registered but not
     * ready yet (e.g. Juspay before `JuspaySdk.configure(...)`) — either way,
     * with why. A gateway module the host never included appears in neither.
     * Call this fresh whenever readiness matters — e.g. right after calling
     * `JuspaySdk.configure(...)` — rather than caching one snapshot, since a
     * handler's readiness can change during the app's lifetime.
     */
    fun gatewayStatus(): GatewayStatusReport {
        val available = mutableListOf<AvailableGateway>()
        val notReady = mutableListOf<UnavailableGateway>()
        val handlerSnapshot = handlers.load()
        val unavailableSnapshot = unavailable.load()
        for (handler in handlerSnapshot.values) {
            when (val readiness = handler.readiness()) {
                is GatewayReadiness.Ready ->
                    available += AvailableGateway(handler.gateway, handler.metadata)
                is GatewayReadiness.NotReady ->
                    notReady += UnavailableGateway(handler.gateway, readiness.reasonCode, readiness.reasonMessage, handler.metadata)
            }
        }
        return GatewayStatusReport(
            paymentSdkVersion = VERSION,
            available = available,
            unavailable = unavailableSnapshot.values.toList() + notReady,
        )
    }

    /**
     * Starts a payment for [order], the host backend's create-order response as it arrived. The
     * envelope is `payment_order_id` (string), `gateway_checkout` (a [PaymentGateway.code]) and
     * `gateway_checkout_config` (object, opaque here and decoded by the matching gateway);
     * `metadata` is optional and echoed back verbatim on every [LokalPaymentEvent.metadata].
     * Unknown root fields are ignored, so a host may pass its whole create-order response when
     * the envelope is its root. The SDK never makes the backend call itself.
     *
     * Events are published to [paymentEvents]: each wraps a gateway's
     * own [PaymentGatewayEvent] with the resolved [gateway][LokalPaymentEvent.gateway] and the
     * host's [metadata][LokalPaymentEvent.metadata]. The wrapped event is an optional
     * [PaymentGatewayEvent.GatewayUi] pair (see its kdoc for what it means and which gateways emit
     * it), then a terminal [PaymentResult]. Every event carries the returned
     * operation ID. This function returns immediately after creating the ID;
     * the host owns repeat-tap prevention and the backend owns payment idempotency.
     *
     * @param order the backend's payment-order JSON, whose root must be an object
     * @return a unique SDK operation ID for correlating this attempt's events
     * @throws InvalidPaymentOrderJsonException when [order] is not an object or violates the
     * envelope. That is a host backend contract violation, not a payment outcome, so it is thrown
     * rather than reported
     * through [paymentEvents]; a known gateway whose module is not included is reported there.
     * The `@Throws` declaration makes handling it mandatory for Swift (`try`) and visible to
     * Java (`throws`). Kotlin has no such rule, so a Kotlin caller wraps the call itself and
     * says so by opting in to [ThrowsInvalidPaymentOrder]; without that the call doesn't compile.
     */
    @ThrowsInvalidPaymentOrder
    @Throws(InvalidPaymentOrderJsonException::class)
    fun pay(order: JsonElement): String {
        logReceivedOrder { order.toString() }
        return pay(reportingInvalidOrder { order.toPaymentOrder() })
    }

    /**
     * [pay] for a caller that holds the order as JSON text — a Swift or React Native bridge,
     * which cannot build a [JsonElement]. Malformed text or a non-object root throws the same
     * [InvalidPaymentOrderJsonException].
     */
    @ThrowsInvalidPaymentOrder
    @Throws(InvalidPaymentOrderJsonException::class)
    fun pay(orderJson: String): String {
        logReceivedOrder { orderJson }
        return pay(
            reportingInvalidOrder {
                val order = try {
                    lenientJson.parseToJsonElement(orderJson)
                } catch (_: IllegalArgumentException) {
                    throw InvalidPaymentOrderJsonException("Payment order JSON is not valid: malformed JSON.")
                }
                order.toPaymentOrder()
            },
        )
    }

    /**
     * Debug-logs the order exactly as the host passed it, before validation, so a rejected order
     * is visible too. Debug level only: the order can carry customer details, so it must never
     * go out at a level that reaches a release build's logs or diagnostics.
     */
    private inline fun logReceivedOrder(crossinline order: () -> String) {
        Log.d { "pay() received order: ${order()}" }
    }

    /**
     * Reports an invalid envelope as a non-fatal before rethrowing it, so a backend contract
     * violation reaches diagnostics even when the host only shows an error. Only the exception's
     * message goes to error logs and diagnostics, never the order, which can carry customer
     * details.
     */
    private inline fun reportingInvalidOrder(parse: () -> PaymentOrder): PaymentOrder =
        try {
            parse()
        } catch (e: InvalidPaymentOrderJsonException) {
            Log.e(throwable = e, tag = INVALID_PAYMENT_ORDER) { e.message.orEmpty() }
            Log.nonFatal(e, extras = mapOf("code" to INVALID_PAYMENT_ORDER)) { e.message.orEmpty() }
            throw e
        }

    private fun pay(order: PaymentOrder): String {
        val operationId = Uuid.random().toString()
        val handler = registeredHandlerOrReportUnavailable(operationId, order) ?: return operationId
        paymentScope.launch {
            // Every gateway gets the GatewayUi pair. A gateway that renders in-place
            // (SELF_REPORTS_UI, i.e. Juspay) emits its own precise Presented; for the rest the
            // SDK emits a default one DEFAULT_PRESENTED_DELAY_MS after the flow starts, unless
            // the terminal result arrives first. Either way it flows through the
            // same handling below, which tracks it and synthesizes the matching Dismissed just
            // before the terminal — so a host never sees a lone Presented.
            var uiPresented = false
            var terminalReceived = false
            val selfReportsUi = GatewayCapability.SELF_REPORTS_UI in handler.capabilities
            val eventMutex = Mutex()
            val presentedJob: Job? = if (selfReportsUi) {
                null
            } else {
                launch {
                    delay(DEFAULT_PRESENTED_DELAY_MS)
                    eventMutex.withLock {
                        emit(operationId, order, PaymentGatewayEvent.GatewayUi.Presented)
                        uiPresented = true
                        Log.d { "${order.gateway} took ownership of payment UI" }
                    }
                }
            }
            flow {
                // Keep creation inside the flow so catch also handles a handler that throws
                // synchronously before returning its gateway event flow.
                emitAll(handler.pay(order.gatewayConfig))
            }
                .catch { throwable -> emit(paymentFlowFailure(order, throwable)) }
                .collect { event ->
                    if (event is PaymentResult) presentedJob?.cancel()
                    eventMutex.withLock {
                        when (event) {
                            is PaymentGatewayEvent.GatewayUi -> {
                                when (event) {
                                    PaymentGatewayEvent.GatewayUi.Presented -> {
                                        uiPresented = true
                                        Log.d { "${order.gateway} presented its UI" }
                                    }

                                    PaymentGatewayEvent.GatewayUi.Dismissed -> {
                                        uiPresented = false
                                        Log.d { "${order.gateway} dismissed its UI" }
                                    }
                                }
                            }

                            is PaymentResult -> {
                                terminalReceived = true
                                if (uiPresented) {
                                    emit(operationId, order, PaymentGatewayEvent.GatewayUi.Dismissed)
                                }
                                logTerminalResult(order.gateway, event)
                            }
                        }
                        emit(operationId, order, event)
                    }
                }
            presentedJob?.cancel()
            if (!terminalReceived) {
                val error = IllegalStateException(
                    "Gateway flow completed without a terminal PaymentResult.",
                )
                Log.e(throwable = error, tag = FLOW_COMPLETED_WITHOUT_RESULT) {
                    "${order.gateway} flow completed without a terminal result"
                }
                Log.unexpected(
                    FLOW_COMPLETED_WITHOUT_RESULT,
                    keys = mapOf(
                        "gateway" to order.gateway.name,
                        "code" to FLOW_COMPLETED_WITHOUT_RESULT,
                    ),
                    throwable = error,
                ) { "gateway flow contract violated for ${order.gateway}" }

                val failure = PaymentResult.Failure(
                    code = FLOW_COMPLETED_WITHOUT_RESULT,
                    message = error.message ?: "Gateway flow completed without a terminal result.",
                )
                eventMutex.withLock {
                    if (uiPresented) {
                        emit(operationId, order, PaymentGatewayEvent.GatewayUi.Dismissed)
                        uiPresented = false
                    }
                    logTerminalResult(order.gateway, failure)
                    emit(operationId, order, failure)
                }
            }
        }
        return operationId
    }

    private fun registeredHandlerOrReportUnavailable(
        operationId: String,
        order: PaymentOrder,
    ): PaymentGatewayHandler? {
        val handler = handlers.load()[order.gateway]
        Log.d { "pay() called for ${order.gateway}, handlerRegistered=${handler != null}" }
        if (handler == null) {
            return rejectPayment(
                operationId = operationId,
                order = order,
                error = unavailableError(order.gateway),
                reason = "no handler registered",
            )
        }

        return when (val readiness = handler.readiness()) {
            GatewayReadiness.Ready -> handler
            is GatewayReadiness.NotReady -> rejectPayment(
                operationId = operationId,
                order = order,
                error = PaymentResult.Failure(
                    code = readiness.reasonCode,
                    message = readiness.reasonMessage,
                ),
                reason = "gateway not ready",
            )
        }
    }

    private fun rejectPayment(
        operationId: String,
        order: PaymentOrder,
        error: PaymentResult.Failure,
        reason: String,
    ): PaymentGatewayHandler? {
        Log.w { "pay() rejected for ${order.gateway}: $reason (${error.code})" }
        Log.unexpected(
            "payment_rejected",
            keys = mapOf("gateway" to order.gateway.name, "reason_code" to (error.code ?: "unknown")),
        ) { "pay() called for ${order.gateway}: $reason" }
        paymentScope.launch { emit(operationId, order, error) }
        return null
    }

    private fun paymentFlowFailure(
        order: PaymentOrder,
        throwable: Throwable,
    ): PaymentResult.Failure {
        Log.nonFatal(throwable, extras = mapOf("gateway" to order.gateway.name)) {
            "${order.gateway} payment flow failed"
        }
        return PaymentResult.Failure(
            code = "payment_flow_failed",
            message = "Payment flow failed unexpectedly.",
        )
    }

    private suspend fun emit(
        operationId: String,
        order: PaymentOrder,
        event: PaymentGatewayEvent,
    ) {
        val paymentEvent = LokalPaymentEvent(
            operationId = operationId,
            paymentOrderId = order.paymentOrderId,
            gateway = order.gateway,
            event = event,
            metadata = order.metadata,
        )
        // Debug level only, like the order in pay(): the body carries the gateway's raw result.
        paymentEvent.resultBody()?.let { body ->
            Log.d { "${order.gateway} terminal result body for $operationId: $body" }
        }
        mutablePaymentEvents.emit(paymentEvent)
    }

    private fun logTerminalResult(gateway: PaymentGateway, result: PaymentResult) {
        val description = "$gateway terminal: ${result.describeForLog()}"
        if (result is PaymentResult.Failure) {
            Log.e { description }
        } else {
            Log.d { description }
        }
    }

    private fun unavailableError(gateway: PaymentGateway): PaymentResult.Failure {
        val reason = unavailable.load()[gateway]
        return if (reason != null) {
            PaymentResult.Failure(code = reason.reasonCode, message = reason.reasonMessage)
        } else {
            PaymentResult.Failure(
                code = "unsupported_gateway",
                message = "No PaymentGatewayHandler registered for gateway " +
                    "$gateway. Did you forget to include that gateway's module, " +
                    "or to call its configure function if it has one?",
            )
        }
    }

    private fun <K, V> updateMap(
        ref: AtomicReference<Map<K, V>>,
        transform: (Map<K, V>) -> Map<K, V>,
    ) {
        while (true) {
            val current = ref.load()
            val next = transform(current)
            if (ref.compareAndSet(current, next)) return
        }
    }

    /**
     * Lists the UPI payment apps currently installed on the device, for a host
     * that wants to show the user a chooser (or decide whether a UPI flow is
     * even worth offering) before creating an order.
     *
     * Results are platform-shaped — see [UpiApp]. **Android** returns every app
     * that can handle `upi://pay`, with real [UpiApp.packageName]s. **iOS**
     * returns matches from a curated URL-scheme catalog; note that iOS's
     * `canOpenURL` only reports an app as present if its scheme is declared in
     * the **host app's** `Info.plist` under `LSApplicationQueriesSchemes`, so an
     * iOS host must list the UPI schemes it cares about there or this returns
     * an empty list.
     *
     * Returns an empty list if detection isn't possible (e.g. on Android
     * before Core's `HostApp` has an Application or Activity to query with).
     */
    fun installedUpiApps(): List<UpiApp> = detectInstalledUpiApps()

    const val VERSION: String = PAYMENT_SDK_VERSION

}
