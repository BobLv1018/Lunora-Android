package com.lladlam.melox.ui.glass

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun glassFeedback() = glassProfile().let {
    if (it.soft || liquidEnabled(it)) GlassFeedback(it) else LocalIndication.current
}

// Default Compose click targets share the light response without installing
// pointer handlers or allocating a backdrop for every visible list item.
private data class GlassFeedback(val profile: GlassProfile) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): androidx.compose.ui.node.DelegatableNode = object : Modifier.Node(), DrawModifierNode {
        private var press: PressInteraction.Press? = null
        private var focused = false
        private var hovered = false

        override fun onAttach() {
            coroutineScope.launch {
                interactionSource.interactions.collect { event ->
                    when (event) {
                        is PressInteraction.Press -> press = event
                        is PressInteraction.Release -> if (press === event.press) press = null
                        is PressInteraction.Cancel -> if (press === event.press) press = null
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                        is HoverInteraction.Enter -> hovered = true
                        is HoverInteraction.Exit -> hovered = false
                    }
                    invalidateDraw()
                }
            }
        }

        override fun onReset() = clearFeedback()
        override fun onDetach() = clearFeedback()
        private fun clearFeedback() {
            press = null
            focused = false
            hovered = false
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if ((press == null && !focused && !hovered) || size.minDimension <= 0f) return
            val point = press?.pressPosition?.takeIf { it != Offset.Unspecified && it.x.isFinite() && it.y.isFinite() } ?: center
            val radius = CornerRadius(minOf(size.minDimension / 2f, 18.dp.toPx()))
            val strength = profile.light * profile.reflection(1f)
            val tint = if (profile.soft) Color(0xfff8e9ff) else Color(0xffb6e4ff)
            val glow = Brush.radialGradient(listOf(Color.White, tint, Color.Transparent),
                point, size.maxDimension * (if (profile.soft) .95f else .68f))
            drawRoundRect(glow, cornerRadius = radius, alpha = if (press != null) .1f + .26f * strength else .1f)
            drawRoundRect(if (focused) Color(0xff598fed) else tint, cornerRadius = radius,
                alpha = if (focused) .9f else .12f + profile.edge * .4f, style = Stroke(if (focused) 2.dp.toPx() else 1.dp.toPx()))
        }
    }
}
