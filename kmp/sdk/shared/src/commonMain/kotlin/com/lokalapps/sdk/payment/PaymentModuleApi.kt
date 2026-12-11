@file:OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)

package com.lokalapps.sdk.payment

/**
 * Payment's API for its own modules: what a gateway module needs from `shared` to register a
 * gateway and report a payment's result. Not for apps. Hidden from Swift.
 *
 * It isn't part of the public API: it's left out of the `api/` files and can change in any
 * release. That's safe because Payment's modules are always used together at one version, the
 * one Payment's Gradle plugin puts on each of them.
 */
@kotlin.native.HidesFromObjC
@RequiresOptIn(level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
annotation class PaymentModuleApi
