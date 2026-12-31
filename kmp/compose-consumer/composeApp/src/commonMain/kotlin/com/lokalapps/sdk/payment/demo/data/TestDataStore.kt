package com.lokalapps.sdk.payment.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalInspectionMode

/**
 * Where the test data a tester saved is kept, so it outlives the app's process. Only a
 * value that differs from its default is kept, so an untouched item follows the default
 * of the build that runs. The values are plain text in the app's own storage.
 */
internal interface TestDataStore {
    fun read(key: String): String?

    /** Keeps [value] under [key]; `null` removes what was kept. */
    fun write(key: String, value: String?)
}

/** Keeps nothing past the process: for previews, which have no app storage. */
internal class InMemoryTestDataStore : TestDataStore {
    private val values = mutableMapOf<String, String>()

    override fun read(key: String): String? = values[key]

    override fun write(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

@Composable
internal fun rememberTestDataStore(): TestDataStore =
    if (LocalInspectionMode.current) remember { InMemoryTestDataStore() } else rememberPlatformTestDataStore()

@Composable
internal expect fun rememberPlatformTestDataStore(): TestDataStore
