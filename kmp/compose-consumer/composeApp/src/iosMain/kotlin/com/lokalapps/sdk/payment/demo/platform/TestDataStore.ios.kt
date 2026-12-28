package com.lokalapps.sdk.payment.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSUserDefaults

private class UserDefaultsTestDataStore : TestDataStore {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun read(key: String): String? = defaults.stringForKey(PREFIX + key)

    override fun write(key: String, value: String?) {
        if (value == null) defaults.removeObjectForKey(PREFIX + key) else defaults.setObject(value, PREFIX + key)
    }

    private companion object {
        const val PREFIX = "saved_test_data."
    }
}

@Composable
internal actual fun rememberPlatformTestDataStore(): TestDataStore = remember { UserDefaultsTestDataStore() }
