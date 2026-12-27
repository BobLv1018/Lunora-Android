package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.glass.meloXGlassAvailable
import com.lladlam.melox.ui.glass.meloXGlassSurface
import com.lladlam.melox.ui.theme.isMeloXDarkTheme

/** Keep Material's swipe, back and inset handling. The inner panel samples the player backdrop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SongGlassSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val playerAnchor = LocalPlayerMenuTarget.current
    if (playerAnchor != null) {
        PlayerMoreMenu(playerAnchor.value, onDismiss, content)
        return
    }
    val shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
    val colors = MaterialTheme.colorScheme
    val dark = isMeloXDarkTheme()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.Transparent,
        contentColor = colors.onSurface,
        scrimColor = Color.Black.copy(alpha = .30f),
        shape = shape,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            Modifier.fillMaxWidth().clip(shape)
                .then(
                    if (meloXGlassAvailable()) {
                        // A small fixed veil keeps text readable even at maximum clarity.
                        Modifier.meloXGlassSurface(
                            shape = shape,
                            surfaceColor = colors.surface.copy(alpha = if (dark) .38f else .48f),
                        ).background(colors.surface.copy(alpha = if (dark) .42f else .50f))
                    } else Modifier.background(colors.surface)
                )
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .imePadding(),
        ) {
            Box(Modifier.fillMaxWidth().height(22.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(42.dp, 5.dp).background(colors.onSurface.copy(alpha = .25f), RoundedCornerShape(50)))
            }
            content()
        }
    }
}
