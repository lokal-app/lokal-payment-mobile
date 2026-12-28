package com.lokalapps.sdk.payment.demo

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private class SharedPreferencesTestDataStore(
    private val preferences: SharedPreferences,
) : TestDataStore {
    override fun read(key: String): String? = preferences.getString(key, null)

    override fun write(key: String, value: String?) {
        preferences.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

@Composable
internal actual fun rememberPlatformTestDataStore(): TestDataStore {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        SharedPreferencesTestDataStore(context.getSharedPreferences("saved_test_data", Context.MODE_PRIVATE))
    }
}
