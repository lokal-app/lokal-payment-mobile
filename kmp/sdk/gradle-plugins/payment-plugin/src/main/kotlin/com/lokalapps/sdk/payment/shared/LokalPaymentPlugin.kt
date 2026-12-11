package com.lokalapps.sdk.payment.shared

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.initialization.Settings

/**
 * The one plugin a host names for the Lokal Payment SDK, in `settings.gradle.kts`:
 *
 * ```
 * plugins {
 *     id("com.lokalapps.sdk.core.settings") version "<core>"
 *     id("com.lokalapps.sdk.payment.settings") version "<payment>"
 * }
 * ```
 *
 * Naming it there puts this jar on the settings classpath, the parent of every module's build-script
 * classpath, and that is its whole job: Core's three plugins find Payment's pieces from any module
 * through [java.util.ServiceLoader], so a host applies Core's plugins and nothing of Payment's.
 *
 *  * Core's settings plugin runs the gateway settings contributors (Juspay's Maven repository).
 *  * Core's host plugin, on the shared KMP module, finds [PaymentHostAdapter], which nests
 *    `lokalSdkHost { payment { gateways = … } }` and contributes the selected gateways' dependencies
 *    and iOS requirements.
 *  * Core's Android host plugin, on the application module, finds [PaymentHostAndroidAdapter],
 *    which registers the gateway Android contributors; Core runs each only when the app ships
 *    that gateway. Juspay's applies `hypersdk.plugin`, which lives on a repository that exists
 *    only after settings, so the settings contributor puts that plugin on each project's
 *    buildscript classpath rather than on this one.
 *
 * The plugin itself only checks that Core's settings plugin is there too, since without it the
 * settings contributors never run and Juspay's artifacts fail to resolve with a far less useful error.
 */
class LokalPaymentPlugin : Plugin<Settings> {

    override fun apply(settings: Settings) {
        settings.gradle.settingsEvaluated {
            if (!settings.pluginManager.hasPlugin(CORE_SETTINGS_PLUGIN)) {
                throw GradleException(
                    "Apply '$CORE_SETTINGS_PLUGIN' in settings.gradle.kts alongside '$PLUGIN_ID': " +
                        "it runs the Lokal Payment SDK's settings-phase setup.",
                )
            }
        }
    }

    private companion object {
        const val PLUGIN_ID = "com.lokalapps.sdk.payment.settings"
        const val CORE_SETTINGS_PLUGIN = "com.lokalapps.sdk.core.settings"
    }
}
