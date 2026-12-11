package com.lokalapps.sdk.payment.juspay.host

import com.lokalapps.sdk.payment.host.LokalGatewayHostAndroidContributor
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Property

/**
 * Juspay's **Android** host contribution: on the host's `com.android.application` module it
 * applies `hypersdk.plugin` (which injects the HyperSDK runtime jars + merchant assets into the
 * APK), forwards the host's Juspay client id into it, and pins the runtime SDK version to
 * :juspay's compile-time `juspay-hypersdk` (not host-configurable, so the fetched runtime SDK
 * can't drift from what :juspay compiled against).
 *
 * Rides the `com.lokalapps.sdk.payment.settings` jar on the settings classpath, like the
 * iOS `JuspayHostContributor` and the settings-phase `JuspaySettingsContributor`, and is
 * registered with Core's Android host plugin by `PaymentHostAndroidAdapter` (found through
 * `META-INF/services/com.lokalapps.sdk.payment.host.LokalGatewayHostAndroidContributor`).
 * `hypersdk.plugin` itself is not on that classpath — [JuspaySettingsContributor] puts it on
 * each project's buildscript classpath instead — so this class never imports it: the plugin is
 * applied by id and its extension is configured through [Property] getters looked up by name.
 *
 * **Gated by Core on [module] (`juspay`)**, in the same spirit as the iOS `JuspayHostContributor`:
 * Core scans the app's transitive dependency graph once and only calls this when the app ships
 * the `:juspay` gateway — usually via a shared KMP module (e.g. `composeApp`), not a direct
 * app-module declaration. So a host that never selects Juspay never pulls in HyperSDK.
 * [contribute] runs on the `com.android.application` module inside Core's `afterEvaluate`, so
 * applying `hypersdk.plugin` here still wires the client id before HyperSDK's own
 * `afterEvaluate` reads it (the forwarding is set synchronously, right after the apply, so it
 * precedes the `afterEvaluate` HyperSDK registers).
 *
 * Because it's only called when Juspay is shipped, a missing [CLIENT_ID_PROPERTY] is a hard
 * error (never a silent skip): a host that depends on Juspay intends to use it. The client id
 * is sourced from the [CLIENT_ID_PROPERTY] gradle property (set once in the host's
 * `gradle.properties`, or via `-P`/`ORG_GRADLE_PROJECT_…`), so it's shared across the host's
 * modules with no per-module DSL.
 */
class JuspayHostAndroidContributor : LokalGatewayHostAndroidContributor {

    override val module = OWNED_MODULE

    override fun contribute(target: Project) {
        // Core already invokes this only on the `com.android.application` module, inside its
        // afterEvaluate, and only when the app transitively ships :juspay — so there's no withId
        // wrapper or self-gate here. Juspay IS in use, so fail loud (rather than skip) if the
        // merchant client id is missing, with a clear message instead of hypersdk's own late error.
        val clientId = target.providers.gradleProperty(CLIENT_ID_PROPERTY).orNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw GradleException(
                "Juspay requires the '$CLIENT_ID_PROPERTY' Gradle property to wire " +
                "HyperSDK into your Android app. Set it in the host's " +
                "gradle.properties (or pass -P$CLIENT_ID_PROPERTY=…). Remove " +
                    "'$OWNED_MODULE' from the selected gateways if you don't use Juspay on Android. " +
                    "Expo apps should set 'juspay.clientId' in the Lokal Payment plugin " +
                    "configuration in app.json/app.config.js.",
            )

        target.pluginManager.apply(HYPERSDK_PLUGIN_ID)

        // hypersdk.plugin reads its own extension in an afterEvaluate it registers during the
        // apply() above; setting the values synchronously here (still inside Core's app-module
        // afterEvaluate) keeps the forwarding ahead of that read.
        val extension = target.extensions.getByName(HYPERSDK_EXTENSION)
        extension.stringProperty("getClientId").set(clientId)
        // Always tracks :juspay's compile-time `juspay-hypersdk` version (see
        // kmp/sdk/gradle/libs.versions.toml) — not host-configurable, so the
        // runtime SDK this plugin fetches can never drift from what :juspay compiled
        // against.
        extension.stringProperty("getSdkVersion").set(DEFAULT_SDK_VERSION)
    }

    /** The extension's class is in the project's classloader, not this one's, so its getters are looked up by name. */
    @Suppress("UNCHECKED_CAST")
    private fun Any.stringProperty(getter: String): Property<String> =
        javaClass.getMethod(getter).invoke(this) as Property<String>

    private companion object {
        const val DEFAULT_SDK_VERSION = "2.2.8-rc.01"

        const val HYPERSDK_PLUGIN_ID = "hypersdk.plugin"
        const val HYPERSDK_EXTENSION = "hyperSdkPlugin"

        // Host-set gradle property carrying the Juspay merchant client id (host's
        // gradle.properties, or -P/ORG_GRADLE_PROJECT_…).
        const val CLIENT_ID_PROPERTY = "juspayClientId"
    }
}
