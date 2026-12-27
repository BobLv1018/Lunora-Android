package com.lladlam.melox.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Share the editor and its storage permission handling with the full-screen route. */
@Composable
fun LocalMetadataEditDialog(fileKey: String, onDismiss: () -> Unit, onSaved: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        LocalMetadataEditScreen(fileKey, onDismiss, onSaved)
    }
}
