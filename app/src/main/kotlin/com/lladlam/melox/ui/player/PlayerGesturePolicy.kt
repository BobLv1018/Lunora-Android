package com.lladlam.melox.ui.player

import kotlin.math.abs

/** A pointer stream has one owner. Reversing or drifting across an axis cannot turn it into a tap. */
internal class ArtworkSwipe(private val slop: Float, private val swipeEnabled: Boolean) {
    enum class Owner { Pending, Artwork, Other }
    var owner = Owner.Pending
        private set

    fun update(x: Float, y: Float, cancelled: Boolean): Owner {
        if (cancelled || !x.isFinite() || !y.isFinite()) owner = Owner.Other
        if (owner == Owner.Pending && x * x + y * y > slop * slop) {
            owner = if (swipeEnabled && abs(x) > abs(y) * 1.15f) Owner.Artwork else Owner.Other
        }
        return owner
    }
}

internal fun canStartPlayerPull(x: Float, y: Float): Boolean =
    x.isFinite() && y.isFinite() && y > abs(x) * 1.15f

internal fun dragCollapseProgress(current: Float, delta: Float, range: Float): Float {
    if (!delta.isFinite() || !range.isFinite() || range < 1f) return current
    return (current + delta / range).coerceIn(0f, .999f)
}

// Do not close the player on a fast flick that has returned to the top.
internal fun releaseClosesPlayer(progress: Float, velocity: Float, density: Float): Boolean =
    progress >= .42f || (progress >= .035f && velocity > 0f && velocity >= 720f * density)
