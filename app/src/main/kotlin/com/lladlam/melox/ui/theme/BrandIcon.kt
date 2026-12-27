package com.lladlam.melox.ui.theme

import android.content.Context
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.lladlam.melox.R
import com.lladlam.melox.ui.settings.stringSetting

internal const val ICON_PRESET = "brand_icon_shape"

internal enum class BrandIcon(val title: String) {
    Original("原版"), Square("方形"), Circle("圆形"), System("系统");

    companion object {
        fun from(name: String) = entries.firstOrNull { it.name == name } ?: Original
    }
}

@Composable
internal fun brandIcon() = BrandIcon.from(stringSetting(ICON_PRESET))

/** Resolve our bundled icon against the platform mask, never launcher theme artwork. */
@Composable
internal fun brandShape(preset: BrandIcon): Shape {
    val context = LocalContext.current
    return when (preset) {
        BrandIcon.Original -> MeloXBrandLogoShape
        BrandIcon.Square -> RectangleShape
        BrandIcon.Circle -> CircleShape
        BrandIcon.System -> remember(context) { systemMask(context) ?: MeloXBrandLogoShape }
    }
}

private fun systemMask(context: Context): Shape? {
    if (Build.VERSION.SDK_INT < 26) return null
    val icon = runCatching { context.getDrawable(R.mipmap.ic_launcher)?.mutate() as? AdaptiveIconDrawable }
        .getOrNull() ?: return null
    icon.setBounds(0, 0, 100, 100)
    val mask = android.graphics.Path(icon.iconMask).takeUnless { it.isEmpty } ?: return null
    return object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            val destination = android.graphics.Path()
            mask.transform(android.graphics.Matrix().apply { setScale(size.width / 100f, size.height / 100f) },
                destination)
            return Outline.Generic(destination.asComposePath())
        }
    }
}
