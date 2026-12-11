// Payment's settings for the app's Kotlin project. @lokal-dev/react-native-core pastes this file into that project's
// build script, with the imports moved to the top. Core's host plugin has already found Payment's hook from the
// settings classpath and nested `payment { }` into `lokalSdkHost`; this file fills that block in. The host applies
// Core's plugin by ID, so there is no `lokalSdkHost { payment { } }` shortcut here; Payment's `payment` function does the same.
import com.lokalapps.sdk.payment.host.LokalGateway
import com.lokalapps.sdk.payment.host.payment
import com.lokalapps.sdk.core.buildtools.LokalSdkHostExtension

// app.json's "gateways", by code and separated by commas, as Payment's config plugin wrote them.
val gatewayCodes = providers.gradleProperty("lokalGateways").orNull.orEmpty()
    .split(',').map(String::trim).filter(String::isNotEmpty)
// Gradle compiles build scripts as Kotlin 1.8, so values() rather than entries.
val knownGateways = LokalGateway.values().toList()
val selectedGateways = gatewayCodes.map { code ->
    knownGateways.find { it.name == code.uppercase() }
        ?: throw GradleException(
            "@lokal-dev/react-native-payment: app.json's gateways has '$code'. " +
                "Known gateways: ${knownGateways.joinToString { it.name.lowercase() }}.",
        )
}.distinct()

the<LokalSdkHostExtension>().payment {
    gateways = selectedGateways
}

// The optional bridge APIs this package's native modules call (kmp/optional-bridges/README.md),
// compiled here next to the selected Payment modules: the `available` variant when the app selected
// the gateway, the `unavailable` one otherwise. Core gives this file `sdkPackageDir`, this package's
// folder, since the project is the app's copy of Core's host, not this package.
fun optionalBridgeDir(gateway: LokalGateway) = sdkPackageDir.resolve(
    "kmp/optional-bridges/${gateway.name.lowercase()}/" + if (gateway in selectedGateways) "available" else "unavailable",
)
kotlin {
    sourceSets {
        commonMain {
            kotlin.srcDir(optionalBridgeDir(LokalGateway.JUSPAY))
        }
    }
}
