package com.lladlam.melox.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.lladlam.melox.MeloXAppVisibility
import com.lladlam.melox.core.lyrics.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.settings.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

/** One draw clock for the visible lines. No composition or scrolling on a word tick. */
@Composable
internal fun rememberLineInkClock(state: MeloXPlaybackUiState, lyrics: AlternativeLyricsState, visible: Boolean): () -> Long {
    val offset = lyrics.advanceMs
    val clock = remember(state, state.mediaId, offset) { mutableLongStateOf(state.presentationPositionMs() + offset) }
    val active = visible && MeloXAppVisibility.isForeground && !lyrics.isUnsynchronized &&
        MeloXSettingsRuntime.lyricWordByWordEnabled && lyrics.timed
    val period = when {
        MeloXSettingsRuntime.reduceMotion || MeloXSettingsRuntime.lyricReduceMotion -> 120L
        LanyinMotionGlobal.tier == LanyinMotionTier.Low -> 80L
        LanyinMotionGlobal.tier == LanyinMotionTier.Mid -> 40L
        else -> 25L
    }
    LaunchedEffect(active, clock, state.isAdvancing, state.isInTransition, period, state.clockSpeed) {
        if (!active) return@LaunchedEffect
        snapshotFlow { state.positionMs }.collectLatest {
            while (isActive) {
                clock.longValue = state.presentationPositionMs() + offset
                if (!state.isAdvancing && !state.isInTransition) return@collectLatest
                delay(period)
            }
        }
    }
    return remember(clock) { { clock.longValue } }
}

private fun LyricLine.side() = when (agent?.alignment) {
    LyricAgentAlignment.Flipped -> TextAlign.End
    LyricAgentAlignment.Center -> TextAlign.Center
    else -> TextAlign.Start
}

@Composable
internal fun SyncedLyricRow(
    line: LyricLine, bright: Boolean, timed: Boolean,
    clock: () -> Long, sizeMultiplier: Float,
    television: Boolean = false,
    viewportAlpha: (() -> Float)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val emphasis = animateFloatAsState(if (bright) 1f else if (television) .56f else .43f,
        tween(if (MeloXSettingsRuntime.reduceMotion || MeloXSettingsRuntime.lyricReduceMotion) 0 else 240), label = "line-emphasis")
    val size = MeloXSettingsRuntime.lyricFontScale.coerceIn(.75f, 1.55f) * sizeMultiplier
    val show = MeloXSettingsRuntime.showLyricTranslation && (bright ||
        MeloXSettingsRuntime.lyricTranslationDisplayMode == MeloXLyricAnnotationDisplayMode.AllLines)
    val roman = MeloXSettingsRuntime.showLyricRomanization && (bright ||
        MeloXSettingsRuntime.lyricRomanizationDisplayMode == MeloXLyricAnnotationDisplayMode.AllLines)
    val voices = remember(line) { line.accompaniment.partition { it.precedesLead(line) } }
    @Composable fun voice(part: LyricLine, backing: Boolean) {
        val scale = if (backing) .72f else 1f
        val align = when {
            !MeloXSettingsRuntime.lyricVocalLayout -> TextAlign.Start
            backing && part.agent == null -> line.side()
            else -> part.side()
        }
        val color = if (backing) colors.onSurfaceVariant else colors.onSurface
        val textStyle = TextStyle(fontSize = (27f * size * scale).sp,
            lineHeight = ((if (television) 32.5f else 35f) * size * scale).sp,
            fontWeight = if (backing) FontWeight.Medium else if (television) FontWeight.ExtraBold else FontWeight.Bold,
            textAlign = align)
        val highlight = bright && timed && MeloXSettingsRuntime.lyricWordByWordEnabled
        ShapedLyricText(part, textStyle, color, Modifier.fillMaxWidth(), highlight, clock,
            inactive = if (television) .56f else .42f)
        if (show && !part.translation.isNullOrBlank()) {
            val translation = remember(part) { part.timedTranslation(forBacking = backing) }
            val factor = size * scale * (MeloXSettingsRuntime.lyricTranslationFontScale / .65f)
            val annotation = TextStyle(fontSize = ((if (television) 14.5f else 17f) * factor).sp,
                lineHeight = ((if (television) 21f else 24f) * factor).sp,
                textAlign = align, fontWeight = FontWeight.SemiBold)
            val ink = colors.onSurface.copy(alpha = MeloXSettingsRuntime.lyricTranslationOpacity.coerceIn(.3f, 1f))
            if (translation == null) Text(part.translation.orEmpty(), Modifier.fillMaxWidth(), color = ink, style = annotation)
            else ShapedLyricText(translation, annotation, ink, Modifier.fillMaxWidth(), highlight, clock,
                inactive = if (television) .74f else .42f)
        }
        if (roman && !part.romanization.isNullOrBlank()) {
            val factor = size * scale * (MeloXSettingsRuntime.lyricRomanizationFontScale / .65f)
            Text(part.romanization.orEmpty(), Modifier.fillMaxWidth(), textAlign = align,
                fontSize = (16f * factor).sp, lineHeight = (22f * factor).sp, color = colors.onSurfaceVariant)
        }
    }
    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = emphasis.value * (viewportAlpha?.invoke() ?: 1f) }) {
        voices.first.forEach { voice(remember(it) { it.asDisplayLine() }, true) }
        voice(line, false)
        voices.second.forEach { voice(remember(it) { it.asDisplayLine() }, true) }
    }
}
