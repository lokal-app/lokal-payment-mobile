package com.lokalapps.sdk.payment.host

import com.lokalapps.sdk.core.buildtools.SdkHostAndroidContributor

/**
 * A gateway's build-time contribution to a host's **Android** application module — the
 * Android sibling of [LokalGatewayHostContributor] (iOS) and of the settings-phase contributors,
 * which implement Core's `SdkSettingsContributor` directly. Core's [SdkHostAndroidContributor] with a Payment-specific identity, so
 * `PaymentHostAndroidAdapter` discovers only Payment's contributors through
 * `META-INF/services/com.lokalapps.sdk.payment.host.LokalGatewayHostAndroidContributor`.
 *
 * Gating is Core's job: the adapter registers these contributors under the Payment Maven group, and Core calls `contribute` on the `com.android.application` module, inside its
 * `afterEvaluate`, only for the contributors whose `module` the app actually ships (directly or
 * transitively through a shared KMP module).
 */
interface LokalGatewayHostAndroidContributor : SdkHostAndroidContributor
