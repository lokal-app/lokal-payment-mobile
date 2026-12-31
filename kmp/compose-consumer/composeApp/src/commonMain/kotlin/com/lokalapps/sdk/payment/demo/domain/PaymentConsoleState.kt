package com.lokalapps.sdk.payment.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.ThrowsInvalidPaymentOrder
import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.upi.UpiApp
import com.lokalapps.sdk.core.logging.Log
import com.lokalapps.sdk.core.logging.LokalLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class PaymentConsoleState(
    private val scope: CoroutineScope,
    private val testDataStore: TestDataStore,
) {
    var listenerReady by mutableStateOf(false)
        private set
    var gatewayReport by mutableStateOf<GatewayStatusReport?>(null)
        private set
    var gatewayStatusError by mutableStateOf<String?>(null)
        private set
    var isRefreshing by mutableStateOf(false)
        private set
    var juspayState by mutableStateOf(JuspayState.Idle)
        private set
    var juspayMessage by mutableStateOf(JUSPAY_IDLE_MESSAGE)
        private set
    var juspayConfigureInput by mutableStateOf(
        testDataStore.read(JUSPAY_CONFIGURE_KEY) ?: defaultJuspayConfigureJson,
    )
        private set
    var juspayLastRequest by mutableStateOf<String?>(null)
        private set
    var juspayCallState by mutableStateOf(LoadState.Idle)
        private set
    var juspayCallError by mutableStateOf<String?>(null)
        private set
    var juspayResult by mutableStateOf<String?>(null)
        private set
    var paymentOrderInputs by mutableStateOf(
        paymentDemos.associate { it.gateway to (testDataStore.read(paymentOrderKey(it.gateway)) ?: it.sampleResponse) },
    )
        private set
    var operation by mutableStateOf<CurrentOperation?>(null)
        private set
    var latestTerminalEvent by mutableStateOf<LokalPaymentEvent?>(null)
        private set
    var events by mutableStateOf<List<LokalPaymentEvent>>(emptyList())
        private set
    var sdkLogs by mutableStateOf<List<DemoLog>>(emptyList())
        private set
    var upiAppsState by mutableStateOf(LoadState.Idle)
        private set
    var upiApps by mutableStateOf<List<UpiApp>>(emptyList())
        private set
    var upiAppsError by mutableStateOf<String?>(null)
        private set

    /** Stands in for a host app with its own back handling; see `HostBackHandlerSection`. */
    var hostConsumesBack by mutableStateOf(false)
    var hostBackPressCount by mutableIntStateOf(0)
        private set

    fun onHostConsumedBackPress() {
        hostBackPressCount++
    }

    private var paymentStartPending by mutableStateOf(false)
    private val earlyTerminalEvents = mutableMapOf<String, LokalPaymentEvent>()

    val paymentInFlight: Boolean
        get() = paymentStartPending ||
            operation?.state == "starting" ||
            operation?.state == "processing"

    val readyGatewayCount: Int
        get() = gatewayReport?.available?.size ?: 0

    val testDataItems: List<TestDataItem>
        get() = listOf(
            TestDataItem(
                key = JUSPAY_CONFIGURE_KEY,
                group = "SDK configuration",
                title = "Juspay initialization",
                subtitle = "initPayload and tenantId",
                preview = configurePreview(juspayConfigureInput),
                value = juspayConfigureInput,
                defaultValue = defaultJuspayConfigureJson,
                status = gatewayUiStatus(gatewayReport, PaymentGateway.JUSPAY),
            ),
        ) + paymentDemos.map { demo ->
            val value = paymentOrderInputs.getValue(demo.gateway)
            TestDataItem(
                key = paymentOrderKey(demo.gateway),
                gateway = demo.gateway,
                group = "Payment orders",
                title = demo.name,
                subtitle = demo.mode,
                preview = paymentOrderPreview(value),
                value = value,
                defaultValue = demo.sampleResponse,
                status = gatewayUiStatus(gatewayReport, demo.gateway),
            )
        }

    val modifiedTestDataCount: Int
        get() = testDataItems.count(TestDataItem::modified)

    private val logger = object : LokalLogger {
        private fun emit(
            level: String,
            message: String,
            tag: String = "payment-sdk",
            detail: String? = null,
        ) {
            scope.launch {
                appendLog(
                    DemoLog(
                        level = level,
                        message = message,
                        tag = tag,
                        detail = detail,
                        receivedAt = currentTimestamp(),
                    ),
                )
            }
        }

        override fun d(tag: String?, forceLog: Boolean, message: () -> String) =
            emit(level = "debug", message = message(), tag = tag ?: "payment-sdk")

        override fun i(tag: String?, forceLog: Boolean, message: () -> String) =
            emit(level = "info", message = message(), tag = tag ?: "payment-sdk")

        override fun w(tag: String?, forceLog: Boolean, message: () -> String) =
            emit(level = "warning", message = message(), tag = tag ?: "payment-sdk")

        override fun e(throwable: Throwable?, tag: String?, forceLog: Boolean, message: () -> String) =
            emit(
                level = "error",
                message = message(),
                tag = tag ?: "payment-sdk",
                detail = throwable?.let(::describeError),
            )

        override fun nonFatal(
            throwable: Throwable,
            extras: Map<String, String>,
            message: () -> String,
        ) = emit(
            level = "non_fatal",
            message = message(),
            detail = buildString {
                append(describeError(throwable))
                if (extras.isNotEmpty()) append("\n$extras")
            },
        )
    }

    fun attach() {
        // One logger for every Lokal SDK in the app, installed through Core.
        Log.setLogger(logger)
        listenerReady = true
        refreshGatewayStatus()
    }

    fun detach() {
        Log.setLogger(null)
        listenerReady = false
    }

    suspend fun collectPaymentEvents() {
        LokalPaymentSdk.paymentEvents.collect { event ->
            events = (events + event).takeLast(30)
            val current = operation
            if (event.event is PaymentGatewayEvent.PaymentResult) {
                when {
                    current?.id == event.operationId -> {
                        latestTerminalEvent = event
                        operation = current.copy(state = event.event.eventLabel())
                    }
                    paymentStartPending -> earlyTerminalEvents[event.operationId] = event
                }
            }
        }
    }

    fun refreshGatewayStatus() {
        isRefreshing = true
        gatewayStatusError = null
        runCatching { LokalPaymentSdk.gatewayStatus() }
            .onSuccess { gatewayReport = it }
            .onFailure { gatewayStatusError = describeError(it) }
        isRefreshing = false
    }

    fun configureJuspay() {
        val request = runCatching { parseJuspayConfigure(juspayConfigureInput) }
            .getOrElse {
                val message = "SDK not called: ${describeError(it)}"
                juspayLastRequest = juspayConfigureInput
                juspayCallState = LoadState.Failed
                juspayCallError = message
                juspayResult = null
                juspayState = JuspayState.Failed
                juspayMessage = message
                return
            }
        juspayLastRequest = juspayConfigureInput
        juspayCallState = LoadState.Loading
        juspayCallError = null
        juspayResult = null
        juspayState = JuspayState.Configuring
        juspayMessage = "Initializing HyperSDK…"
        runCatching {
            val (initPayload, tenantId) = request
            configureJuspaySdk(initPayload, tenantId ?: "juspayindia")
        }
            .onSuccess {
                juspayCallState = LoadState.Loaded
                juspayResult = "null"
                juspayState = JuspayState.Ready
                juspayMessage = "HyperSDK is initialized and ready for a sandbox payment."
            }
            .onFailure {
                juspayCallState = LoadState.Failed
                juspayCallError = describeError(it)
                juspayState = JuspayState.Failed
                juspayMessage = describeError(it)
            }
        refreshGatewayStatus()
    }

    fun scanUpiApps() {
        upiAppsState = LoadState.Loading
        upiAppsError = null
        runCatching { LokalPaymentSdk.installedUpiApps() }
            .onSuccess {
                upiApps = it
                upiAppsState = LoadState.Loaded
            }
            .onFailure {
                upiAppsError = describeError(it)
                upiAppsState = LoadState.Failed
            }
    }

    @OptIn(ThrowsInvalidPaymentOrder::class)
    fun startPayment(demo: PaymentDemo) {
        if (paymentInFlight) return
        val request = paymentOrderInputs.getValue(demo.gateway)
        paymentStartPending = true
        earlyTerminalEvents.clear()
        latestTerminalEvent = null
        operation = CurrentOperation(
            gateway = demo.gateway.code,
            id = null,
            state = "starting",
            request = request,
        )
        // The console's editable text is the backend's create-order response; the SDK
        // validates the envelope itself and throws on a contract violation.
        runCatching { LokalPaymentSdk.pay(orderJson = request) }
            .onSuccess { operationId ->
                paymentStartPending = false
                val earlyTerminalEvent = earlyTerminalEvents.remove(operationId)
                earlyTerminalEvents.clear()
                latestTerminalEvent = earlyTerminalEvent
                operation = CurrentOperation(
                    gateway = demo.gateway.code,
                    id = operationId,
                    state = earlyTerminalEvent?.event?.eventLabel() ?: "processing",
                    request = request,
                )
            }
            .onFailure {
                paymentStartPending = false
                earlyTerminalEvents.clear()
                operation = CurrentOperation(
                    gateway = demo.gateway.code,
                    id = null,
                    state = "failed_to_start",
                    request = request,
                    error = describeError(it),
                )
            }
    }

    fun saveTestData(item: TestDataItem, value: String) {
        if (item.key == JUSPAY_CONFIGURE_KEY) {
            juspayConfigureInput = value
        } else {
            val gateway = requireNotNull(item.gateway)
            paymentOrderInputs = paymentOrderInputs + (gateway to value)
        }
        // Kept only while it differs from the default, so "reset" leaves nothing behind.
        testDataStore.write(item.key, value.takeIf { it != item.defaultValue })
    }

    fun resetAllTestData() {
        juspayConfigureInput = defaultJuspayConfigureJson
        paymentOrderInputs = defaultPaymentOrderInputs()
        testDataStore.write(JUSPAY_CONFIGURE_KEY, null)
        paymentDemos.forEach { testDataStore.write(paymentOrderKey(it.gateway), null) }
    }

    fun clearLogs() {
        sdkLogs = emptyList()
    }

    fun clearEvents() {
        events = emptyList()
    }

    private fun appendLog(log: DemoLog) {
        sdkLogs = (sdkLogs + log).takeLast(30)
    }
}

internal const val JUSPAY_CONFIGURE_KEY = "juspay-configure"

internal fun paymentOrderKey(gateway: PaymentGateway): String = "order:${gateway.code}"

private fun defaultPaymentOrderInputs(): Map<PaymentGateway, String> =
    paymentDemos.associate { it.gateway to it.sampleResponse }

@Composable
internal fun rememberPaymentConsoleState(): PaymentConsoleState {
    val scope = rememberCoroutineScope()
    val testDataStore = rememberTestDataStore()
    return remember(scope, testDataStore) { PaymentConsoleState(scope, testDataStore) }
}

@Composable
internal fun PaymentConsoleEffects(state: PaymentConsoleState) {
    DisposableEffect(state) {
        state.attach()
        onDispose(state::detach)
    }
    LaunchedEffect(state) {
        state.collectPaymentEvents()
    }
}
