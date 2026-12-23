package com.lokalapps.sdk.payment.upi

// iOS gives an app no way to read another app's icon, and the SDK carries none of its own.
actual fun UpiApp.loadIconPng(): ByteArray? = null

actual fun UpiApp.iconFileUri(): String? = null
