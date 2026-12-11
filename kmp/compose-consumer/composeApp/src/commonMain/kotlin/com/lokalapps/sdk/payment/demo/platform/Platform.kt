package com.lokalapps.sdk.payment.demo

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal expect fun platformLabel(): String

internal expect fun currentTimestamp(): String

/**
 * Keeps editor content scrollable above the keyboard. Both platforms rely on
 * Compose for IME insets; Android's host uses adjustNothing to avoid doubling.
 */
internal expect fun Modifier.platformImePadding(): Modifier

/** Whether the platform has a system back press a host could intercept. */
internal expect val hasSystemBackPress: Boolean

/** Consumes system back presses while [enabled]. Does nothing where [hasSystemBackPress] is false. */
@Composable
internal expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
