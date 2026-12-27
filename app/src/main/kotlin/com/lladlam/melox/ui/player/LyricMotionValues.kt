package com.lladlam.melox.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.mutableStateMapOf

/** One owner per panel and animation track. Only effects may allocate a motion. */
internal class LyricMotionValues(private val initial: Float = 0f) {
    private val live = mutableStateMapOf<Int, Animatable<Float, AnimationVector1D>>()

    fun value(index: Int): Float = live[index]?.value ?: initial

    fun motion(index: Int) = live.getOrPut(index) { Animatable(initial) }

    fun affectedBy(next: Set<Int>): Set<Int> = live.keys.toSet() + next

    fun retain(next: Set<Int>) {
        if (next.isEmpty()) live.clear()
        else live.keys.toList().forEach { if (it !in next) live.remove(it) }
    }
}
