package com.lladlam.melox.ui.glass

import android.content.Context
import android.graphics.Outline
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewOutlineProvider
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlin.math.min
import kotlin.math.roundToInt

// Only operate on the app's own background View. The Compose root and window stay untouched.
private class XiaomiMaterialApi {
    private val view = View::class.java
    private val int = Integer.TYPE
    private val background = view.getMethod("setMiBackgroundBlurMode", int)
    private val radius = view.getMethod("setMiBackgroundBlurRadius", int)
    private val mode = view.getMethod("setMiViewBlurMode", int)
    private val type = runCatching { view.getMethod("setMiBackgroundBlurType", int) }.getOrNull()
    private val glass = view.getMethod("setMiGlass", FloatArray::class.java)
    private val radii = view.getMethod("setMiGlassBlurRadius", int, int)
    private val bloom = view.getMethod("setGlassBloom", FloatArray::class.java)
    private val material = view.getMethod("setMiViewMaterialType", int)
    private val mix = runCatching { view.getMethod("setMixEffectEnabled", java.lang.Boolean.TYPE) }.getOrNull()
    private val blends = view.methods.firstOrNull {
        it.name == "setMiBackgroundBlendColors" && it.parameterTypes.size == 1 &&
            List::class.java.isAssignableFrom(it.parameterTypes[0]) &&
            it.parameterTypes[0].isAssignableFrom(ArrayList::class.java)
    }

    private fun clearBlend(target: View) {
        runCatching { mix?.invoke(target, false) }
        runCatching { blends?.invoke(target, arrayListOf<android.graphics.Point>()) }
    }

    fun applyTo(target: View, p: GlassProfile, dark: Boolean, previous: GlassProfile?) {
        val small = p[GlassDial.SmallBlur].roundToInt()
        val large = p[GlassDial.LargeBlur].roundToInt()
        if (previous == null) {
            clearBlend(target)
            background.invoke(target, 1)
        }
        val changeBlur = previous == null || previous[GlassDial.SmallBlur] != p[GlassDial.SmallBlur] ||
            previous[GlassDial.LargeBlur] != p[GlassDial.LargeBlur]
        if (changeBlur) radius.invoke(target, p.samplingRadius(target.resources.displayMetrics.density))
        if (previous == null) {
            mode.invoke(target, 1)
            clearBlend(target)
            type?.invoke(target, 0)
        }
        glass.invoke(target, p.material(dark))
        if (changeBlur) radii.invoke(target, small, large)
        bloom.invoke(target, p.bloom())
        if (previous == null) material.invoke(target, 1)
        target.invalidate()
    }

    fun clear(target: View) {
        runCatching { material.invoke(target, 0) }
        clearBlend(target)
        runCatching { radius.invoke(target, 0) }
        runCatching { mode.invoke(target, 0) }
        runCatching { background.invoke(target, 0) }
    }
}

private val api by lazy {
    if (Build.VERSION.SDK_INT >= 33 && Build.MANUFACTURER.equals("Xiaomi", true)) {
        runCatching { XiaomiMaterialApi() }.getOrNull()
    } else null
}

private var rejected by mutableStateOf(false)

@Composable
internal fun systemGlassEnabled(): Boolean {
    if (api == null || rejected || !LocalView.current.isHardwareAccelerated ||
        MeloXSettingsRuntime.frostedGlassEnabled || LanyinMotionGlobal.tier.frostedFallback) return false
    val context = LocalContext.current
    val foreground = com.lladlam.melox.MeloXAppVisibility.isForeground
    return androidx.compose.runtime.remember(context, foreground) {
        runCatching { Settings.Secure.getInt(context.contentResolver, "background_blur_enable", 1) != 0 }
            .getOrDefault(false)
    }
}

private class MaterialCarrier(context: Context) : View(context) {
    var capsule = true
        set(value) {
            if (field == value) return
            field = value
            invalidateOutline()
        }
    private var profile: GlassProfile? = null
    private var dark = false
    private var applied: GlassProfile? = null
    private var scheduled = false
    private val updateMaterial = Runnable {
        scheduled = false
        if (isAttachedToWindow && width > 0 && height > 0) render()
    }

    private fun schedule() {
        if (scheduled || !isAttachedToWindow) return
        scheduled = true
        postOnAnimation(updateMaterial)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        invalidateOutline()
        if (applied == null) schedule()
    }
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                // HyperOS reads the outline for refraction even when clipToOutline is off.
                // The Compose parent already clips the corners of a docked surface.
                if (capsule) outline.setRoundRect(0, 0, view.width, view.height, min(view.width, view.height) / 2f)
                else outline.setRect(0, 0, view.width, view.height)
            }
        }
        clipToOutline = true
    }

    fun configure(value: GlassProfile, isDark: Boolean) {
        if (value == profile && dark == isDark) return
        profile = value
        dark = isDark
        schedule()
    }

    private fun render() {
        val p = profile ?: return
        val renderer = api ?: return
        if (rejected) return
        runCatching { renderer.applyTo(this, p, dark, applied) }.onSuccess { applied = p }.onFailure {
            renderer.clear(this)
            rejected = true
            Log.w("MeloXGlass", "System material unavailable, using Compose", it)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        schedule()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(updateMaterial)
        scheduled = false
        applied = null
        api?.clear(this)
        super.onDetachedFromWindow()
    }
}

// A non-interactive carrier only on persistent pills. Lists and animated droplets use
// the same profile in their own draw passes, without allocating a View for every row.
@Composable
internal fun BoxScope.HyperOsGlassLayer(capsule: Boolean = true) {
    val profile = glassProfile()
    if (!profile.soft || !systemGlassEnabled()) return
    val dark = isMeloXDarkTheme()
    AndroidView(
        modifier = Modifier.matchParentSize(),
        factory = { MaterialCarrier(it) },
        update = {
            it.capsule = capsule
            it.configure(profile, dark)
        },
    )
}
