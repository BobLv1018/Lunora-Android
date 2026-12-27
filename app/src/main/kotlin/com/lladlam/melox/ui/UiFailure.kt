package com.lladlam.melox.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

// LaunchedEffect and rememberCoroutineScope are cancelled on navigation. A
// failed request with its own timeout still needs to reach the retry UI.
internal fun Throwable.isUiCancellation(): Boolean {
    var cause: Throwable? = this
    repeat(8) {
        val current = cause ?: return false
        if (current is CancellationException) return current !is TimeoutCancellationException
        cause = current.cause
    }
    return false
}

internal inline fun <T> Result<T>.onUiFailure(report: (Throwable) -> Unit): Result<T> =
    onFailure { if (!it.isUiCancellation()) report(it) }
