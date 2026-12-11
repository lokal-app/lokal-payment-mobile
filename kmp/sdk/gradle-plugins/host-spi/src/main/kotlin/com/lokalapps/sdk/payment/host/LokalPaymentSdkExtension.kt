package com.lokalapps.sdk.payment.host

/**
 * Backs the `payment { }` block inside Core's `lokalSdkHost { }`: the gateway selection, and nothing
 * else. `PaymentHostAdapter` nests it there when Core's host plugin is applied, so it exists only for a
 * host that named `com.lokalapps.sdk.payment.settings` in its settings. The
 * iOS half of a host (framework name, Xcode project, Info.plist, schemes) is declared once for
 * every Lokal SDK through Core's `lokalSdkHost { ios { … } }`, not per SDK.
 *
 * [gateways] is the host's **complete** gateway selection, and the only supported way to get
 * gateway modules onto the classpath. The host names the entries directly —
 * `import com.lokalapps.sdk.payment.host.LokalGateway.*` once at the top of its build script,
 * then `lokalSdkHost { payment { gateways = listOf(JUSPAY, UPI_INTENT) } }`. [LokalGateway] is deliberately *not* mirrored as
 * properties of this extension: that would put six non-settings into this DSL's autocomplete and
 * make every new gateway two edits instead of one. Payment's host adapter adds one Maven coordinate
 * per entry (plus `:shared` unconditionally) to the applying module's `commonMain`, at the
 * Payment plugin's own version. A host does not — and must not — declare
 * `implementation("com.lokalapps.sdk.payment:<gateway>")` itself; doing so alongside an empty
 * [gateways] is detected and fails the build with a message that says so, since the alternative
 * is a silent "no handler registered for gateway X" at runtime. Selecting here rather than
 * declaring coordinates is what makes every gateway's version equal to the plugin's by
 * construction instead of by convention. The same list drives the iOS contributions, so a
 * gateway left out of it contributes nothing to the generated `Package.swift` either.
 */
open class LokalPaymentSdkExtension {
    var gateways: List<LokalGateway> = emptyList()
}

/**
 * Every gateway module a host can ship, and the Maven artifactId it publishes under (group
 * `com.lokalapps.sdk.payment`, version supplied by the Payment plugin). How a host selects from
 * these is [LokalPaymentSdkExtension.gateways]'s concern, documented there.
 *
 * The single source of truth for "which gateways exist". A
 * gateway absent from here is unreachable by every host, so **adding an entry is a required step
 * when adding a gateway** (see docs/adding-a-new-gateway.md).
 *
 * [artifactId] must match the gateway's Gradle project name, since that is what it publishes as
 * and what each contributor's `OWNED_MODULE` resolves to (the Payment plugins gate by comparing
 * the two). Nothing validates the match at configuration time — a mismatch surfaces as an
 * unresolved dependency naming a coordinate the host never wrote.
 *
 * Not listed, deliberately: `:shared`, which the Payment plugin adds unconditionally (a host
 * with no gateways still needs `LokalPaymentSdk`), and `:webview`, which is an `implementation`
 * detail of [WEB_CHECKOUT] and never host-facing.
 */
enum class LokalGateway(val artifactId: String) {
    RAZORPAY_CHECKOUT("razorpay-checkout"),
    RAZORPAY_CUSTOM_UI("razorpay-customui"),
    UPI_INTENT("upi-intent"),
    NATIVE_IAP("native-iap"),
    JUSPAY("juspay"),
    WEB_CHECKOUT("web-checkout"),
}
