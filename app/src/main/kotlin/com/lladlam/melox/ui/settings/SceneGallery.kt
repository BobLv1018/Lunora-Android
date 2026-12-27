package com.lladlam.melox.ui.settings

import android.content.Context
import android.net.Uri
import com.lladlam.melox.core.preparePicture
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class BackgroundScene(val label: String) { Home("首页"), Player("全屏播放器") }

internal data class SceneSlot(val scene: BackgroundScene, val dark: Boolean) {
    val key = "wallpaper_${scene.name}_${if (dark) "dark" else "light"}"
    val mask = "${key}_mask"
    val glass = "${key}_lens"
    val blur = "${key}_blur"
    val opacity = "${key}_opacity"
    val defaultMask = if (scene == BackgroundScene.Home) .68f else .42f
    val defaultBlur = if (scene == BackgroundScene.Home) 0f else 8f
}

/** Store a downsampled, orientation-corrected private copy. A temporary picker
 * URI is never saved as a wallpaper, and replacing one slot cannot prune another. */
internal object SceneGallery {
    private val lock = Mutex()
    private val allowed = Regex("[0-9a-f]{32}[.]jpg")
    fun accepts(name: String) = name.matches(allowed)
    fun file(context: Context, name: String): File? {
        if (!accepts(name)) return null
        return File(File(context.filesDir, "scene-images"), name)
    }

    suspend fun replace(context: Context, slot: SceneSlot, uri: Uri?) = withContext(Dispatchers.IO) {
        lock.withLock {
            val old = MeloXSettingsPreferences.string(context, slot.key)
            val name = if (uri == null) "" else UUID.randomUUID().toString().replace("-", "") + ".jpg"
            val target = file(context, name)
            try {
                if (uri != null && target != null) {
                    val image = requireNotNull(context.contentResolver.openInputStream(uri))
                        .use { it.preparePicture(1920) }
                    target.parentFile?.mkdirs()
                    target.outputStream().use { out -> out.write(image.jpeg); out.fd.sync() }
                }
                check(MeloXSettingsPreferences.persistScene(context, slot, name)) { "背景保存失败，请检查可用空间" }
            } catch (failure: Throwable) {
                target?.delete()
                throw failure
            }
            val referenced = BackgroundScene.entries.flatMap { scene ->
                listOf(false, true).map { MeloXSettingsPreferences.string(context, SceneSlot(scene, it).key) }
            }
            if (old !in referenced) file(context, old)?.delete()
            // Sweep interrupted imports on the next explicit edit only.
            File(context.filesDir, "scene-images").listFiles()?.filter {
                accepts(it.name) && it.name !in referenced && it.isFile
            }?.forEach { it.delete() }
            Unit
        }
    }
}
