package com.lokalapps.sdk.payment.juspay.host

import com.lokalapps.sdk.core.buildtools.SdkSettingsContributor
import org.gradle.api.initialization.Settings

/**
 * Juspay's settings-phase contribution to a host build. Bundled by the
 * `com.lokalapps.sdk.payment.settings` jar and discovered by Core's settings plugin via
 * ServiceLoader. Two jobs:
 *
 *  1. Adds in.juspay's Maven repository, so `hypersdk.plugin` and the runtime jars / merchant
 *     assets it injects can be resolved.
 *  2. Puts `hypersdk.plugin` itself on the root project's buildscript classpath. The jar lives only
 *     on that repository, which does not exist until this contributor runs, so it can never sit
 *     on the settings classpath with the rest of Payment. A project's buildscript classpath is
 *     resolved after settings, where the repository is already there, and every subproject's
 *     build-script classloader has the root's as its parent, so the application module can apply
 *     the plugin by id without declaring it. One resolution per build, however many modules the
 *     app has (an Expo app autolinks dozens). That is what lets [JuspayHostAndroidContributor]
 *     ride the settings classpath and still apply the plugin by id, and what spares the host a
 *     Payment-specific plugin on its application module.
 *
 * Contributes unconditionally (the settings phase can't see the module dependency graph): an
 * unused Maven repository is a harmless no-op, and the plugin jar is small. Nothing Juspay
 * happens unless the host selects the `JUSPAY` gateway; both the iOS `JuspayHostContributor`
 * and the Android `JuspayHostAndroidContributor` are gated on that.
 */
class JuspaySettingsContributor : SdkSettingsContributor {

    override fun contribute(settings: Settings) {
        settings.pluginManagement.repositories.maven { it.setUrl(JUSPAY_MAVEN_URL) }
        settings.dependencyResolutionManagement.repositories.maven { it.setUrl(JUSPAY_MAVEN_URL) }
        settings.gradle.beforeProject { project ->
            // The root only: subprojects inherit its buildscript classloader. A project's buildscript
            // classpath resolves against its own repositories, not the settings-managed ones, so the
            // host's plugin repositories (for the plugin's Kotlin and JSON dependencies) are mirrored
            // here alongside Juspay's.
            if (project != project.rootProject) return@beforeProject
            project.buildscript.repositories.addAll(settings.pluginManagement.repositories)
            project.buildscript.repositories.maven { it.setUrl(JUSPAY_MAVEN_URL) }
            project.buildscript.dependencies.add("classpath", HYPERSDK_PLUGIN)
        }
    }

    private companion object {
        // in.juspay's own Maven repo, needed both to resolve hypersdk.plugin and for the runtime
        // jars/merchant assets hypersdk.plugin injects into whichever project applies it.
        const val JUSPAY_MAVEN_URL = "https://maven.juspay.in/jp-build-packages/hyper-sdk/"

        /** Juspay's Gradle plugin, applied by [JuspayHostAndroidContributor] on the application module. */
        const val HYPERSDK_PLUGIN = "in.juspay:hypersdk.plugin:2.0.6"
    }
}
