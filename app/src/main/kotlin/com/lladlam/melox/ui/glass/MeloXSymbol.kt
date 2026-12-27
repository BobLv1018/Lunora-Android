package com.lladlam.melox.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import com.lladlam.melox.R
import com.lladlam.melox.ui.animation.MeloXMotion

/** Per-page ink scale. Library detail pages use 0.85f; everything else keeps 1f. */
val LocalMeloXIconScale = compositionLocalOf { 1f }

/**
 * ## 图标尺寸的三个旋钮（2026-10-25 定案，互相独立，默认值 = 0.6.5 观感）
 *
 * 上游 0.7.0 的 `0.83` **一个常量背了两个互不相关的职责**：
 *   ① 补偿 `ss16`（字体特性，墨迹 ×1.27）—— 只对 SF 字形有意义；
 *   ② 让手绘/矢量图标不贴边 —— 与字体无关，是纯设计选择。
 * 两者被绑死在同一处：字体一变（换版本 / 被 subset 裁掉 / 平台不认 feature），
 * ① 静默消失而 ② 照旧生效，净效果就从 1.055 掉到 0.83。本 fork 10-22 删掉 `ss16`
 * 之后正是如此 —— 图标整体小 17%（用户：「合并上游后 tab、播放页图标偏小」）。
 *
 * ⇒ 现在拆成三个旋钮，各自独立可调：
 *
 * | 旋钮 | 管谁 | 机制 | 0.6.5（默认） | 上游 0.7.0 |
 * |---|---|---|---|---|
 * | [MeloXSfGlyphScale]   | SF 字形 | `textSize` | 1f | 1.055（= 1.271 × 0.83） |
 * | [MeloXVectorIconScale]| 手绘 / 矢量 | 绘制期缩放 | 1f（铺满） | 0.83f |
 * | [MeloXInkFitTarget]   | 字形间归一 | em 目标 | null（不归一） | 0.98f |
 *
 * ### 为什么 SF 用 `textSize` 而不是继续用绘制期 `withTransform`
 * `MeloXNowPlayingCoreControls` 里 `rememberSfChevronSpec` 用 `Paint.getTextBounds`
 * 量 chevron 的 `pitch` —— 绘制期缩放**不改变测量结果**，于是测量值比实际渲染大 17%，
 * 滚动接缝位置对不上。放 `textSize` 后测量与渲染同源。（上游那处口径分裂仍在。）
 *
 * ### 想切到上游观感
 * 三个一起改：`1.055f` / `0.83f` / `0.98f`。**必须一起切** —— 上游那组数值本身就
 * 让「字形比手绘大 27%」，只切一个会把口径重新弄分裂。
 */
// ⚠ `internal` 而非 `private`：`MeloXIconMetricsTest` 要断言这两个默认值 ——
//   防止有人为了「试一下」改了数字却忘记改回来（那会让全仓图标静默变尺寸，
//   而且这种改动在 diff 里只是两个数字，code review 极容易漏掉）。
internal const val MeloXSfGlyphScale = 1f
internal const val MeloXVectorIconScale = 1f

/**
 * 手绘 / 矢量的视觉缩放入口（合并上游后由 0.7.0 引入，现只服务 [MeloXVectorIconScale]）。
 *
 * 1f ⇒ 恒等：直接返回 `this`，不叠 save/scale/restore。调用点（`LibraryScreen` 7 处 /
 * `MeloXIOSNowPlayingScene` / `MeloXNowPlayingCoreControls`）无需改动。
 */
internal fun Modifier.meloXIconDrawingScale(): Modifier {
    if (MeloXVectorIconScale == 1f) return this
    return drawWithContent {
        val pivot = Offset(size.width / 2f, size.height / 2f)
        withTransform({ scale(MeloXVectorIconScale, MeloXVectorIconScale, pivot) }) {
            this@drawWithContent.drawContent()
        }
    }
}

/**
 * 图标尺寸的**三种口径**（2026-10-25 排查记录，别再混用）。
 *
 * ⚠ 用户报障：「home 和 setting 跟其他 sf 字形的格式不太一样……最初是一样的，
 *   后面这两个图标是我改的，播放页其他图标我也改过，可能导致了范围不一样」。
 *   属实 —— 现在图标尺寸有三套互不相同的算法：
 *
 *   ① **SF 字形**（Explore / Library / Play / Pause / chevron…）
 *      走 [MeloXSymbolIcon] → `SfGlyphIcon`，按 `iconSize`(sp) 渲染。
 *      墨迹 = iconSize × 字形固有比例（实测 `play.fill` 净 0.615×0.688 em）。
 *   ② **字体度量换算型**（Mic / Plus）
 *      `iconSize × INK_UNITS/UPM × VIEWPORT/INK_H`，精确还原 ① ⇒ 天然对齐。
 *   ③ **铺满盒子型**（Home / Settings 的 VectorDrawable；Star / MoreVertical /
 *      HeartPulse 的手绘 Canvas）
 *      墨迹 = 调用方给的盒子（21/24dp），**完全无视 `iconSize`**。
 *
 *   ⇒ ③ 与 ① 的比例天然不一致：① 的墨迹只占 em 的 ~0.69~0.83，③ 占盒子 100%。
 *     但 ③ 的两个 VectorDrawable（`melox_home_tab` viewport 1000×1000、
 *     `ic_melox_brand_gear` 1093×1091）路径本身**铺满 viewport**，所以放大是
 *     真实存在的；而实测它们同屏只有 23.2dp / 16.5dp 高（SF 的 Library 是
 *     19.8dp），说明**盒子尺寸与 iconSize 也没对上**。
 *
 *   ⚠ 2026-10-25 试过给 ③ 加 0.83 归一 → 与 `meloXIconDrawingScale()` 的 0.83
 *     **相乘成 0.689**，Home/Settings 反而缩得过小（用户当场指出「过小」），已撤回。
 *     ⇒ 要调 ③ 只能动**盒子尺寸**（调用方给的 `Modifier.size`），不要再叠绘制期缩放。
 */

/**
 * Semantic icon inventory aligned with SF Symbols names. The bundled SF font is
 * the only icon font used by this component; unresolved symbols fail fast.
 */
enum class MeloXSymbol(
    val sfSymbolName: String,
    val materialLigature: String,
) {
    Home("house", "home"),
    Explore("safari", "explore"),
    Library("music.note.list", "library_music"),
    Settings("gear", "settings"),
    Person("person.crop.circle", "account_circle"),
    Search("magnifyingglass", "search"),
    ChevronLeft("chevron.left", "chevron_left"),
    ChevronRight("chevron.right", "chevron_right"),
    ChevronUpDown("chevron.up.chevron.down", "unfold_more"),
    Xmark("xmark", "close"),
    Ellipsis("ellipsis", "more_horiz"),
    Clock("clock", "schedule"),
    Plus("plus", "add"),
    Download("arrow.down.circle", "download"),
    Share("square.and.arrow.up", "ios_share"),
    Mail("paperplane", "mail"),
    Message("message", "chat_bubble"),
    Info("info.circle", "info"),
    Heart("heart", "favorite"),
    // 「心动模式」品牌图标：心形轮廓 + 贯穿心跳线（ECG）。三态模式按钮专用。
    HeartPulse("heart", "favorite"),
    Star("star", "star"),
    List("list.bullet", "format_list_bulleted"),
    Check("checkmark", "check"),
    ArrowUp("arrow.up.circle.fill", "arrow_upward"),
    ArrowDown("arrow.down.circle", "arrow_downward"),
    Refresh("arrow.clockwise", "refresh"),
    MusicNote("music.note", "music_note"),
    Calendar("calendar", "calendar_month"),
    Flame("flame.fill", "local_fire_department"),
    RadioWaves("dot.radiowaves.left.and.right", "graphic_eq"),
    Walk("figure.walk.motion", "directions_walk"),
    Sparkles("sparkles", "auto_awesome"),
    Quote("quote.bubble", "format_quote"),
    Devices("display", "devices"),
    Landscape("rectangle.landscape.rotate", "screen_rotation"),
    PictureInPicture("pip", "picture_in_picture"),
    Apps("circle.grid.2x2.fill", "apps"),
    Microphone("mic", "mic"),
    Storage("internaldrive", "storage"),
    Cloud("icloud", "cloud"),
    Bug("ladybug", "bug_report"),
    Play("play.fill", "play_arrow"),
    Pause("pause.fill", "pause"),
    Previous("backward.fill", "skip_previous"),
    Next("forward.fill", "skip_next"),
    Shuffle("shuffle", "shuffle"),
    Repeat("repeat", "repeat"),
    RepeatOne("repeat.1", "repeat_one"),
    Infinity("infinity", "all_inclusive"),
    Lyrics("quote.bubble", "lyrics"),
    AutoMix("waveform", "graphic_eq"),
    AddToPlaylist("text.badge.plus", "playlist_add"),
    Trash("trash", "delete"),
    Moon("moon", "bedtime"),
    Switch("switch.2", "swap_horiz"),
    Book("book.pages", "menu_book"),
    Comment("bubble.left", "chat_bubble"),
    Volume("speaker.wave.2.fill", "volume_up"),
    Queue("text.line.first.and.arrowtriangle.forward", "queue_music"),
    MoreVertical("ellipsis", "more_vert"),
    Circle("circle", "radio_button_unchecked"),
    CheckCircle("checkmark.circle.fill", "check_circle"),
    Unknown("questionmark.circle", "help"),
}

enum class MeloXSymbolVariant {
    Regular,
    Fill,
}

/**
 * Full SF Pro contains the SF Symbols PUA glyphs, but four newer symbols used
 * by MeloX are absent from this build. Keep the old subset as a tiny fallback
 * for exactly those glyphs.
 */
private val MeloSfSubsetOnlyCodePoints = emptySet<Int>()

private val MeloXSfSymbolCodePoints = mapOf(
    "house" to 0xe88a,
    "safari" to 0xe87a,
    "music.note.list" to 0xe03d,
    "gear" to 0xe8b8,
    "person.crop.circle" to 0xe853,
    "magnifyingglass" to 0xe8b6,
    "chevron.left" to 0xe5cb,
    "chevron.right" to 0xe5cc,
    "chevron.up.chevron.down" to 0xe5d7,
    "xmark" to 0xe5cd,
    "ellipsis" to 0xeae1,
    "clock" to 0xe8b5,
    "plus" to 0xe145,
    "square.and.arrow.up" to 0xe80d,
    "message" to 0xe0cb,
    "info.circle" to 0xe88f,
    "heart" to 0xe87e,
    "list.bullet" to 0xe896,
    "checkmark" to 0xe5ca,
    "arrow.down.circle" to 0xf181,
    "paperplane" to 0xe163,
    "arrow.up.circle.fill" to 0xf182,
    "arrow.clockwise" to 0xe5d5,
    "music.note" to 0xe405,
    "calendar" to 0xe935,
    "flame.fill" to 0xef55,
    "dot.radiowaves.left.and.right" to 0xe51e,
    "figure.walk.motion" to 0xe536,
    "sparkles" to 0xe65f,
    "quote.bubble" to 0xe244,
    "display" to 0xe333,
    "pip" to 0xe8aa,
    "circle.grid.2x2.fill" to 0xe9b0,
    "rectangle.landscape.rotate" to 0xe1c1,
    "mic" to 0xe029,
    "internaldrive" to 0xe1db,
    "ladybug" to 0xe868,
    "play.fill" to 0xe037,
    "pause.fill" to 0xe034,
    "backward.fill" to 0xe045,
    "forward.fill" to 0xe044,
    "shuffle" to 0xe043,
    "repeat" to 0xe040,
    "repeat.1" to 0xe041,
    "infinity" to 0xeb3d,
    "waveform" to 0xe1b8,
    "text.badge.plus" to 0xe03b,
    "trash" to 0xe872,
    "moon" to 0xe51c,
    "switch.2" to 0xe429,
    "book.pages" to 0xea19,
    "bubble.left" to 0xe0cb,
    "speaker.wave.2.fill" to 0xe050,
    "text.line.first.and.arrowtriangle.forward" to 0xec0b,
    "questionmark.circle" to 0xe8fd,
    "checkmark.circle.fill" to 0xe86c,
)

@Composable
fun MeloXSymbolIcon(
    symbol: MeloXSymbol,
    modifier: Modifier = Modifier,
    color: Color,
    variant: MeloXSymbolVariant = MeloXSymbolVariant.Regular,
    iconSize: TextUnit = 24.sp,
    contentDescription: String? = null,
) {
    // ★★ 2026-10-25（用户：「大部分图标大小都有些不对」）：**在入口统一按字形墨迹归一**。
    //
    //   为什么必须在入口、而不是只在 SF 字形那一支：本函数有 6 条互不相同的绘制路径
    //   （SF 字形 / 品牌矢量 gear / mic / plus / star / 手绘 more-vertical），
    //   它们各自的"尺寸"定义完全不同（有的按 sp、有的按盒子、有的按字体度量换算）。
    //   只归一其中一支 ⇒ 同一行里又出现两种尺寸（这个坑 2026-10-25 已踩过）。
    //   ⇒ 归一 `iconSize` 后，6 条路径拿到的是**同一个已校正的字号**，
    //     再由各自的换算逻辑还原成墨迹，视觉高度才对得齐。
    //
    //   依据：SF 字体里各符号的 ink_h/em 从 0.195（ellipsis）到 1.200
    //   （rectangle.landscape.rotate），差 6 倍 —— 这才是"大部分图标都不对"的真因。
    //   数据见 [MeloXGlyphInkHeight]。
    val iconScale = LocalMeloXIconScale.current
    val fittedIconSize = meloXInkFittedIconSize((iconSize.value * iconScale).sp, symbol.sfSymbolName)
    val iconModifier = modifier.meloXIconDrawingScale()
    // Brand overrides: these SF Symbol glyphs are replaced by traced vectors.
    //   Settings  -> the MeloX chainring disc instead of the SF gear.
    //   Microphone-> ic_melox_mic, extracted from the same `mic` glyph with its
    //                broken stem winding fixed (see the drawable's header note).
    // Both the bottom-bar Settings tab and the Settings-list "通用" item flow
    // through this symbol, so they pick up the brand disc automatically; likewise
    // every 听歌识曲 entry (search field + Home quick action card) gets the
    // sealed-off microphone without any change at the call sites.
    when (symbol) {
        MeloXSymbol.Cloud -> {
            // The bundled font subset lacks icloud. Both navigation styles use this vector.
            val cloud = remember {
                Path().apply {
                    moveTo(6.3f, 19f)
                    cubicTo(3.4f, 19f, 1.5f, 17.1f, 1.5f, 14.4f)
                    cubicTo(1.5f, 12.1f, 3.1f, 10.2f, 5.4f, 9.8f)
                    cubicTo(6f, 6.9f, 8.6f, 4.9f, 11.7f, 4.9f)
                    cubicTo(15.3f, 4.9f, 18f, 7.4f, 18.4f, 10.8f)
                    cubicTo(20.8f, 10.9f, 22.5f, 12.6f, 22.5f, 14.9f)
                    cubicTo(22.5f, 17.3f, 20.6f, 19f, 18.2f, 19f)
                    close()
                }
            }
            val style = if (variant == MeloXSymbolVariant.Fill) Fill else Stroke(1.8f, join = StrokeJoin.Round)
            Canvas(iconModifier.semantics { contentDescription?.let { this.contentDescription = it } }) {
                val factor = min(size.minDimension, fittedIconSize.toPx()) / 24f
                val origin = center - Offset(12f * factor, 12f * factor)
                withTransform({
                    translate(origin.x, origin.y)
                    scale(factor, factor, Offset.Zero)
                }) { drawPath(cloud, color, style = style) }
            }
            return
        }
        MeloXSymbol.Circle -> {
            val density = LocalDensity.current
            val diameter = with(density) { fittedIconSize.toPx() }
            Canvas(
                modifier = iconModifier.semantics {
                    contentDescription?.let { this.contentDescription = it }
                },
            ) {
                val stroke = diameter * .065f
                drawCircle(
                    color = color,
                    radius = ((diameter * .42f) - stroke / 2f).coerceAtLeast(0f),
                    style = Stroke(width = stroke),
                )
            }
            return
        }
        // ── 2026-10-25 图标大统一 ────────────────────────────────────────────
        //
        // 用户原话：「相当一部分图标在 0.6.2 后被我引入，那些原本可能是 sf 字形，
        //   现在可能就是单纯的矢量……真正统一，**无损转 sf 字形**，
        //   然后保证跟之前一模一样」。
        //
        // ### 事实核对（git 历史 + 字体实测）
        // · **0.6.0**（用户开始提 PR 的版本）里 `MeloXSymbolIcon` **只有一条路径**，
        //   100% 走 `SfGlyphIcon`，**没有任何矢量特例** —— 这就是"最初是一样的"。
        // · 之后陆续引入 9 个矢量特例（Settings 齿轮 / mic / plus / ellipsis /
        //   heart / repeat / repeat.1 / shuffle / infinity）。它们与 SF 路径的
        //   **尺寸口径完全不同**：矢量铺满调用方盒子，SF 按 `iconSize`(sp) 渲染
        //   ⇒ 同一行里必然参差。这就是「大部分图标大小都不对」的机制来源。
        //
        // ### 做法：5 个转 SF，6 个保留矢量

        // 直接删掉特例分支让它们回落到文件末尾的 `SfGlyphIcon`
        // ⇒ 与 0.6.0 **完全同一条渲染路径**（"无损"的最强保证：
        //   不是"调成看起来像"，而是"走同一段代码"）：
        //     mic 0.699×1.045 ｜ plus 0.496×0.483 ｜ ellipsis 0.488×0.111
        //     heart 0.970×0.896 ｜ infinity 0.828×0.392
        // （`heart` 这里指 `MeloXSymbol.Heart` 普通收藏心；`MeloXSymbol.HeartPulse`
        //   是心动模式品牌图标，**不**在此列，见下方保留矢量。）
        //
        // ### ⚠ 保留矢量的 6 个（2026-10-25 裁定 + 队列页回归修复）
        //   · **Settings**：MeloX 品牌链轮盘是**品牌资产**，不是通用齿轮。
        //     虽然 SF 有 `gear`（0x10035F，4 轮廓 / 18 齿 / 实心盘 + 中心孔），
        //     但它带 3 根辐条，且是从 macOS 齿轮演化的通用图标 —— 换成它等于
        //     **改掉品牌识别**。已实测对比 7 个 SF 版本/字族（Rounded/Text/
        //     Display/Compact × Text/Rounded + 项目内 2 个字体），**没有任何一个
        //     与品牌盘一致**。⇒ 保留矢量。

        //     无法转 SF。
        //   · **Shuffle / Repeat / RepeatOne**：播放模式品牌字形。几何来自

        //     对应轮廓，绕向已归一化），与播放页「列表按钮右上角徽标」
        //     `ScenePlaybackModeBadge` **逐像素同源**。2026-10-25 的「图标大统一」

        //     图标变粗、与徽标口径不一致（用户 2026-10-25 报障）。恢复矢量兜底。
        //   · **HeartPulse**：心动模式品牌图标（心形轮廓 + 贯穿 ECG 心跳线），同样
        //     复用 [HeartPulseVectorIcon]，与播放页徽标同源。若回落 SF 的 `heart`
        //     字形会变成普通收藏心、丢失 ECG 线（用户报障「图标不见了，采用的是
        //     音乐库那个版本的」）。
        //
        //   这些保留项**尺寸口径必须统一**：矢量路径绘制盒 = `iconSize` 体系
        //   （Settings/Home/Star 走 [meloXVectorRenderSize]；Shuffle/Repeat/RepeatOne
        //   走 `MeloXPlaybackModeGlyph` 的 `iconSize × inkEm`；HeartPulse 铺满盒子），
        //   而不是"铺满调用方盒子"。
        //   ⚠ 不要再叠第二层绘制期缩放：`meloXIconDrawingScale()` 已是 0.83，
        //      再乘一次会变成 0.689（2026-10-25 已踩过，Settings 当场缩得过小）。
        MeloXSymbol.Settings -> {
            // ⚠⚠ 必须用**原始** `iconSize`，不能用 `fittedIconSize`：
            //   `fittedIconSize` 已按 gear 的 ink_h/em(1.086) 把 24sp 缩到 21.65sp
            //   （那是给 **SF 字形**用的归一）。矢量路径再过一次
            //   `meloXVectorRenderSize` 就是**双重归一** ⇒ 实测墨迹只有 17.8dp，
            //   比 Library 的 19.5dp 小 9%（2026-10-25 真机实测）。
            //
            // ⚠ `inkFill = 1.0`：gear 的 pathData bbox = (1.05,1.38)-(1093.76,1089.47)，
            //   viewport 1093×1091 ⇒ 占宽 99.97% / 占高 99.73%，**几乎完全铺满**。
            //   写 0.912 会把它放到 21.4dp（过大）—— 那个数是把"墨迹/em"误当成
            //   "墨迹/viewport"算出来的，已修正。
            Icon(
                painter = painterResource(R.drawable.ic_melox_brand_gear),
                contentDescription = contentDescription,
                modifier = Modifier
                    .requiredSize(meloXVectorRenderSize(iconSize))
                    .then(iconModifier),
                tint = color,
            )
            return
        }
        MeloXSymbol.Home -> {
            // Home 底栏用**自绘矢量**（`melox_home_tab`，按用户给的图描的），不用 SF 的 house
            // 字形。2026-10-25 从 `MeloXApp.RootGlyphIcon` 的特例迁进来，与 Settings 同一条路
            // —— 此前它由 `Icon(painter, Modifier.size(23.6.dp))` 直接铺满盒子，**绕过**
            // 本函数，于是底栏出现"两种口径"（用户原话：「home 和 setting 跟其他 sf 字形的
            // 格式不太一样」）。
            //
            // ⚠ 尺寸口径：`meloXVectorRenderSize(iconSize)` ⇒ 盒子 = iconSize，路径铺满
            //   viewport（-0.1~999.6 / 1000）⇒ 墨迹 ≈ 24dp。0.6.5 里 Home 就是 24dp 盒子
            //   铺满 = 23.86dp，**逐像素等价**。
            //   那个 23.6dp 是 0.83 时代的过度补偿（23.6 × 0.825 ≈ 19.5dp，用来对齐当时的
            //   Library 19.5dp）；0.83 撤掉后两者同比放大，23.6dp 已无意义，已删除。
            //
            // ⚠ 同 Settings：用**原始** `iconSize`，不要用 `fittedIconSize`（那是给 SF 字形
            //   算 ink_h/em 用的），否则矢量会被双重归一。
            Icon(
                painter = painterResource(R.drawable.melox_home_tab),
                contentDescription = contentDescription,
                modifier = Modifier
                    .requiredSize(meloXVectorRenderSize(iconSize))
                    .then(iconModifier),
                tint = color,
            )
            return
        }
        MeloXSymbol.Heart -> {
            // The bundled font can resolve heart.fill to the outline glyph.
            val side = with(LocalDensity.current) { iconSize.toDp() }
            Box(iconModifier, contentAlignment = Alignment.Center) {
                Canvas(Modifier.requiredSize(side).semantics {
                    if (contentDescription != null) this.contentDescription = contentDescription
                }) {
                    val w = size.minDimension
                    val heart = Path().apply {
                        moveTo(.5f*w, .9f*w)
                        cubicTo(.39f*w,.82f*w,.05f*w,.57f*w,.05f*w,.34f*w)
                        cubicTo(.05f*w,.08f*w,.34f*w,.01f*w,.5f*w,.23f*w)
                        cubicTo(.66f*w,.01f*w,.95f*w,.08f*w,.95f*w,.34f*w)
                        cubicTo(.95f*w,.57f*w,.61f*w,.82f*w,.5f*w,.9f*w)
                        close()
                    }
                    if (variant == MeloXSymbolVariant.Fill) drawPath(heart, color)
                    drawPath(heart, color, style = Stroke(w * .075f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                }
            }
            return
        }
        MeloXSymbol.Star -> {
            // ⚠ 同 Settings：用**原始** `iconSize`，避免与 `fittedIconSize` 双重归一。
            StarVectorIcon(
                modifier = iconModifier,
                color = color,
                iconSize = iconSize,
                contentDescription = contentDescription,
                variant = variant,
            )
            return
        }
        // ── 播放模式品牌字形：保留矢量，不走 SF 字形 ──────────────────────────
        //
        // 这三个（随机 / 循环 / 单曲循环）与「心动模式」是**播放模式专用品牌字形**，

        // 与播放页「列表按钮右上角徽标」`ScenePlaybackModeBadge` **逐像素同源**。
        //

        //   `drawText`），导致：① 左侧两个（随机 / 循环）看起来变粗、与播放页徽标
        //   口径不一致（用户 2026-10-25 报障「队列页四个按钮的左边两个过粗」）；
        //   ② 轮廓经 `drawText` 渲染在小尺寸下发虚、不如矢量 `drawPath` 干净。
        // ⇒ 这里恢复矢量兜底，强制与播放页徽标同款。
        MeloXSymbol.Shuffle, MeloXSymbol.Repeat, MeloXSymbol.RepeatOne -> {
            PlaybackModeVectorIcon(
                symbol = symbol,
                modifier = iconModifier,
                color = color,
                iconSize = iconSize,
                contentDescription = contentDescription,
            )
            return
        }
        // 「心动模式」品牌矢量：心形轮廓 + 贯穿 ECG 心跳线。
        // 选 B 方案 = 纯单色（激活=黑、未激活=白），只靠形状区分。
        // ★ 与播放页徽标（ScenePlaybackModeBadge）逐像素同源。
        // ⚠ 绝不能回落 SF 的 `heart` 字形：那只是普通收藏心，会被读成「音乐库收藏」
        //   图标，且丢失心动模式专属的 ECG 线（用户 2026-10-25 报障
        //   「心动模式的图标不见了，现在采用的是音乐库那个版本的」）。
        MeloXSymbol.HeartPulse -> {
            // ★ 品牌矢量图标必须按 `iconSize` 约束绘制盒：不能让 `HeartPulseVectorIcon`
            //   内部的 `min(size)` 被调用方的 `fillMaxSize` 撑成铺满卡片的巨图。
            //   发现页卡片即此场景——同卡片的 SF 字形靠 `iconSize`(textSize) 控大小，
            //   唯独 HeartPulse 走内部 min(size)，被 fillMaxSize 撑大（2026-10-25 用户报
            //   「首页/发现页的心动模式图标变成了巨大图标」）。
            //   改用 `Modifier.size(iconSize)`：盒固定为 iconSize，矢量按盒绘制，与
            //   同页 SF 字形视觉尺寸一致。播放页徽标 / 音乐库入口是 `HeartPulseVectorIcon`
            //   的直接调用、自带 `Modifier.size(...)`，不走此分支，不受影响。
            HeartPulseVectorIcon(
                modifier = Modifier.size(iconSize.value.dp),
                color = color,
                contentDescription = contentDescription,
            )
            return
        }
        else -> Unit
    }
    // ⚠ SF 字形**不走** `meloXIconDrawingScale()`：它的尺寸由 [MeloXSfGlyphScale] 在
    //   `textSize` 里给（见 SfGlyphIcon），与「手绘/矢量」的 [MeloXVectorIconScale] 分开。
    //   绘制期缩放的副作用是 `Paint.getTextBounds` 量不到 —— `MeloXNowPlayingCoreControls`
    //   的 chevron 测量正踩这个坑，所以字形必须走字号。
    // An optional icon must never prevent the enclosing menu from opening.
    val codePoint = MeloXSfSymbolCodePoints[symbol.sfSymbolName]
        ?: MeloXSfSymbolCodePoints.getValue(MeloXSymbol.Unknown.sfSymbolName)
    SfGlyphIcon(
        codePoint = codePoint,
        modifier = modifier,
        color = color,
        // ★ 2026-10-25 终局：**不做字形间归一**（[MeloXInkFitTarget] = null），
        //   `fittedIconSize` 目前恒等于 `iconSize`。
        //   保留取值点是为了将来单独讨论「字形之间更一致」时有唯一入口：
        //   届时只把 MeloXInkFitTarget 设成 0.98f，调用点不动。
        //   （历史：曾按 0.98em 目标放大偏小字形，但会让 play.fill / forward.fill
        //    超过 0.6.5 的原始大小，与「恢复合并前尺寸」冲突。）
        iconSize = fittedIconSize,
        contentDescription = contentDescription,
        weight = if (variant == MeloXSymbolVariant.Fill) FontWeight.Medium else FontWeight.Normal,
    )
}

/**

 * glyf 表逐字形实测，2026-10-25）。
 *
 * ⚠ 这张表是「图标大小不一致」的**唯一真相**：`SfGlyphIcon` 用
 *   `canvas.drawText` 按 `iconSize`(sp) 渲染字形，墨迹高度 = iconSize × 本表值。
 *   所以同一个 iconSize 下，`rectangle.landscape.rotate`（1.200）比
 *   `ellipsis`（0.195）**大 6 倍** —— 这不是谁写错了数字，而是 SF 字体里
 *   各符号的设计墨迹本来就差得很远。
 *
 * ⚠ 只收录 `MeloXSfSymbolCodePoints` 里真实用到的符号；新增符号时**必须补测**
 *   （用 fontTools 读 glyf 的 yMax-yMin / unitsPerEm），否则会退回不归一。
 */
internal val MeloXGlyphInkHeight: Map<String, Float> = mapOf(
    "rectangle.landscape.rotate" to 1.200f,
    "ladybug" to 1.149f,
    "figure.walk.motion" to 1.118f,
    "book.pages" to 1.115f,
    "sparkles" to 1.114f,
    "square.and.arrow.up" to 1.102f,
    "trash" to 1.087f,
    "gear" to 1.086f,
    "flame.fill" to 1.056f,
    "arrow.clockwise" to 1.051f,
    "mic" to 1.045f,
    "house" to 1.025f,
    "message" to 1.023f,
    "paperplane" to 1.023f,
    "pip" to 1.023f,
    "quote.bubble" to 1.010f,
    "bubble.left" to 1.010f,
    "safari" to 0.996f,
    "person.crop.circle" to 0.996f,
    "clock" to 0.996f,
    "info.circle" to 0.996f,
    "arrow.down.circle" to 0.996f,
    "arrow.up.circle.fill" to 0.996f,
    "questionmark.circle" to 0.996f,
    "checkmark.circle.fill" to 0.996f,
    "moon" to 0.988f,
    "music.note.list" to 0.984f,
    "music.note" to 0.984f,
    "display" to 0.984f,
    "text.line.first.and.arrowtriangle.forward" to 0.949f,
    "magnifyingglass" to 0.928f,
    "circle.grid.2x2.fill" to 0.927f,
    "switch.2" to 0.922f,
    "text.badge.plus" to 0.919f,
    "shuffle" to 0.910f,
    "repeat.1" to 0.900f,
    "calendar" to 0.899f,
    "waveform" to 0.899f,
    "heart" to 0.896f,
    "repeat" to 0.895f,
    "dot.radiowaves.left.and.right" to 0.877f,
    "chevron.up.chevron.down" to 0.864f,
    "speaker.wave.2.fill" to 0.861f,
    "chevron.left" to 0.848f,
    "chevron.right" to 0.848f,
    "checkmark" to 0.834f,
    "internaldrive" to 0.833f,
    "play.fill" to 0.827f,
    "plus" to 0.806f,
    "pause.fill" to 0.795f,
    "xmark" to 0.777f,
    "backward.fill" to 0.767f,
    "forward.fill" to 0.767f,
    "list.bullet" to 0.713f,
    "infinity" to 0.578f,
    "ellipsis" to 0.195f,
)

/**
 * 归一目标：只对**偏小**的字形生效（ink_h/em < 本值才会被放大）。
 *
 * ⚠ 当前**未被引用**（[MeloXInkFitTarget] = null ⇒ 归一整体关闭）。保留取值备查：
 *   将来要开归一，直接用 0.98f（≈ SF 图标 ink_h/em 的中位数，实测 56 个符号中位 0.984），
 *   配合 [MeloXInkFitMinScale] = 1f ⇒ 「ink_h/em ≥ 0.98 的字形完全不动」，
 *   大的（gear 1.086）保持大，只把明显偏小的补上来。
 */
private const val MeloXGlyphTargetInk = 0.98f

/**
 * 「设计上就扁」的符号：按**高度**对齐会把它们放大到失真，所以单独给归一目标。
 *
 * ⚠ 这些不是"画错了"，而是 SF 符号本来就这样：
 *   · `ellipsis`（横向三点）ink_h/em 只有 **0.195** —— 若按 0.98 对齐要放大 5 倍，
 *     三点会变成三根粗棒。正确做法是**保持原样**（scale=1），只做轻微补偿。
 *   · `infinity`（∞）0.578、`list.bullet` 0.713 —— 都是宽扁形，同理。
 * ⇒ 对它们把目标降到"够用即可"，避免被 1.35 上限硬顶后仍显得突兀。
 */
private val MeloXFlatGlyphTarget: Map<String, Float> = mapOf(
    // 三点：只补 1.15 倍（视觉上"略大一点"，但仍是三点），不再追高度。
    "ellipsis" to 0.195f * 1.15f,
    // ∞ 与列表：补到接近方形图标的视觉重量（各自 ~1.2 倍）。
    "infinity" to 0.578f * 1.20f,
    "list.bullet" to 0.713f * 1.20f,
)

/**
 * 单次归一的缩放范围。
 *
 * ⚠⚠ 2026-10-25 第二次修正：**MinScale 从 0.75 提到 1.0**，即「只放大偏小的字形，
 *   不压缩偏大的」。
 *
 * ### 为什么
 * 第一版把范围设成 [0.75, 1.35]，本意是"把明显偏大/偏小的都拉回中间"。但真机实测
 * （底栏 tab，缩放已改回 1.0）发现它把 0.6.5 本来就正常的字形**压小了**：
 *     safari        0.6.5 = 23.9dp → 归一后 22.0dp（-8%）
 *     music.note.list 0.6.5 = 23.6dp → 归一后 22.0dp（-7%）
 *     gear          0.6.5 = 26.1dp → 归一后 22.0dp（-16%）
 * 用户对照 0.6.5 反馈「tab 图标好像比 0.6.5 小」，这就是原因。
 *
 * ### 0.6.5 的真实行为
 * 0.6.5 **完全没有归一**：墨迹 = iconSize × ink_h/em，大的字形（gear 1.086）
 * 天然比小的（ellipsis 0.195）大 5 倍。用户从未抱怨这件事 —— 说明 SF 字体的
 * 原始比例是设计意图，不该被"平均化"。
 *
 * ### 因此归一的目标收窄为
 * 只补**明显偏小**的字形（play.fill 0.827 / forward.fill 0.767 / ellipsis 0.195
 * 这类在同一行里显得过小的），让它们不至于比相邻图标小一圈；
 * 而 ink_h/em ≥ 0.98 的字形**一律保持原样**（= 0.6.5 行为）。
 */
private const val MeloXInkFitMaxScale = 1.35f
private const val MeloXInkFitMinScale = 1f

/**
 * 字形墨迹归一的**目标墨迹高度**（em）—— **null = 不归一**（2026-10-25 定案，
 * 与本仓三个旋钮默认 1f 配套）。
 *
 * 0.6.5 从未归一：墨迹 = `iconSize × ink_h/em`，gear(1.086) 比 ellipsis(0.195) 大 5~6 倍
 * 是 SF 字体本身的原始比例，用户从未抱怨过。而归一（哪怕只放大偏小的）会把
 * `play.fill`(+18%) / `forward.fill`(+28%) 这类字形**放大到超过 0.6.5**
 * ⇒ 与「回到合并前大小」的目标直接冲突，所以默认关闭。
 *
 * 表格 [MeloXGlyphInkHeight] 与算法**原样保留**：将来若要在「整体尺寸 = 0.6.5」
 * 的前提下单独讨论「字形之间更一致」，把它设成 0.98f 即可（= 上游 0.7.0 的行为），
 * 不要顺手打开 —— 一旦打开，播放页的传输键会明显大于 0.6.5。
 *
 * ⚠ 这张表是按 **`ss16` 关闭**（标准字形）实测的，与上游 0.7.0 的语境不同：上游开着
 *   ss16（墨迹统一 ×1.27），所以他要的 0.98 与我们的 0.98 不是同一个视觉目标。
 *   本仓要开的话应重新标定，不要抄上游的数字。
 */
internal val MeloXInkFitTarget: Float? = null

/**
 * 把 `iconSize` 按字形墨迹归一，使各符号的**视觉高度**接近一致。
 *
 * 未收录的符号原样返回（宁可不动，也不要猜一个系数）。
 */
internal fun meloXInkFittedIconSize(iconSize: TextUnit, sfSymbolName: String): TextUnit {
    val globalTarget = MeloXInkFitTarget ?: return iconSize
    val ink = MeloXGlyphInkHeight[sfSymbolName] ?: return iconSize
    if (ink <= 0f) return iconSize
    // 「设计上就扁」的符号用各自的温和目标，避免被按高度对齐放大到失真。
    val target = MeloXFlatGlyphTarget[sfSymbolName] ?: globalTarget
    val raw = target / ink
    val scale = raw.coerceIn(MeloXInkFitMinScale, MeloXInkFitMaxScale)
    if (scale == 1f) return iconSize
    // TextUnit 只能用 sp 重建：入参本身就是 sp（默认 24.sp），按比例缩放即可。
    return (iconSize.value * scale).sp
}

/**
 * **矢量图标**的统一尺寸：让它的墨迹高度与「同 iconSize 的 SF 字形」一致。
 *
 * ### 为什么需要它
 * `MeloXSymbolIcon` 有两类实现，尺寸口径必须严格区分：
 *   · **SF 字形**：按 `iconSize`(sp) 渲染，墨迹 = iconSize × 该字形 ink_h/em。
 *   · **矢量/手绘**：Canvas 或 VectorDrawable **铺满**调用方给的盒子，
 *     墨迹 = 盒子尺寸（与 iconSize 无关）。
 *     → 若直接铺满，盒子大小就成了唯一变量，和 SF 字形的字号体系**天然对不上**
 *       （这就是用户说的「范围不一样」）。
 *
 * ### 2026-10-25 修正：不再乘 0.98 目标
 * 第一版写 `iconSize × 0.98 / inkFill`，本意是"对齐到统一墨迹高"。但
 * [MeloXInkFitMinScale] 改成 1f 后（只放大偏小的、不压缩偏大的），SF 字形
 * 已经回到 0.6.5 原始比例；矢量再乘 0.98 反而比 SF 小 2%。
 * ⇒ 现在直接用 `iconSize / inkFill`：矢量墨迹 = 盒子 × 自身占比，
 *   与「ink_h/em = 1.0 的 SF 字形」等价，量级正确。
 *
 * @param inkFill 该矢量的墨迹占其绘制盒的比例（铺满 = 1.0；星形外接圆 ≈ 0.92）。
 */
@Composable
private fun meloXVectorRenderSize(iconSize: TextUnit, inkFill: Float = 1f): Dp {
    val density = LocalDensity.current
    val safeFill = if (inkFill <= 0f) 1f else inkFill
    return remember(density, iconSize, safeFill) {
        with(density) { (iconSize.toPx() / safeFill).toDp() }
    }
}

private const val MIC_UPM = 2048f
private const val MIC_INK_UNITS = 2140f
// ic_melox_mic.xml 的 viewport 与墨迹高度。
private const val MIC_VIEWPORT = 24f
private const val MIC_INK_H = 23.90f

// 该 glyph 由两条独立轮廓（竖直棒 + 水平棒）组成，两条都是实体，无绕向问题。
// 字体墨迹 bbox = (255,-103)-(1905,1547)，即 1650 × 1650 units。
private const val PLUS_UPM = 2048f
private const val PLUS_INK_UNITS = 1650f
// ic_melox_plus.xml 的 viewport 与墨迹高度（18.29 ≈ 1650/2048 × 24 缩放后，与字模同形）。
private const val PLUS_VIEWPORT = 24f
private const val PLUS_INK_H = 18.29f

/**
 * 听歌识曲麦克风。字体里那支 `mic` 字形（U+1002B0）在 nonzero 规则下自身是破的
 * —— 竖杆绕向与其余实体相反，在「拾音弧底部」「底座横线」两处被挖成孔，
 *   所以改为使用 [R.drawable.ic_melox_mic]：同一字形 glyf 轮廓的 1:1 提取，
 *   只把竖杆绕向翻过来，余下像素逐点未变（推导见该 drawable 的头部注释）。
 *
 * ⚠ **尺寸刻意不跟随调用方的 Box**：SF 字形本来就是按 `iconSize`（sp）渲染的，
 *   外面的 18dp / 22dp 图标盒只起占位作用 —— mic 的墨迹纵向本来就会溢出。
 *   所以这里照字体的度量换算，而不是直接把矢量塞进 `modifier`：
 *     字体 unitsPerEm = 2048，mic 墨迹 = 1431 × 2140 单位
 *     ⇒ 墨迹 = iconSize × 2140/2048，默认 24.sp 时 = 16.77 × 25.08 dp
 *     本矢量墨迹占 23.90/24 ⇒ 渲染尺寸 = 墨迹 ÷ (23.90/24)
 *   这样默认 24.sp 得到 25.2dp，首页快捷卡那种 `iconSize = 72.sp` 的大水印得到
 *   75.6dp，**任何字号下都与原字形同尺寸**，换成矢量不会被压缩掉光学字号。
 *
 * ⚠ alpha 走 [androidx.compose.ui.draw.alpha] 而不是带 alpha 的 tint。单路径
 *   fill 本身不会双重混合，但一旦将来把它拆成多条路径，逐路径施加的
 *   ColorFilter.tint 会在轮廓叠合处二次混合出深斑；图层级 alpha 免疫这个问题。
 */
@Composable
private fun MicrophoneVectorIcon(
    modifier: Modifier,
    color: Color,
    iconSize: TextUnit,
    contentDescription: String?,
) {
    val density = LocalDensity.current
    val renderSize = remember(density, iconSize) {
        val emPx = with(density) { iconSize.toPx() }
        with(density) { (emPx * MIC_INK_UNITS / MIC_UPM * MIC_VIEWPORT / MIC_INK_H).toDp() }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(R.drawable.ic_melox_mic),
            contentDescription = contentDescription,
            // ⚠ 必须 requiredSize 而不是 size：`size()` 会服从父约束，而调用方给的
            //   18dp / 22dp 图标盒只是占位，mic 本来就会溢出它。用 `size()` 会被
            //   压成 18dp（实测墨迹掉到 12 × 18 dp，整整小三成）—— `requiredSize`
            //   才等价于原来 Canvas 里按 24.sp 自由绘制的行为。
            modifier = Modifier.requiredSize(renderSize).alpha(color.alpha),
            tint = color.copy(alpha = 1f),
        )
    }
}

/**
 * SF Symbols `plus`（U+10017C）的矢量兜底。
 *
 * 换矢量的动机 —— 原先走 `SfGlyphIcon` 靠 `Paint.getTextBounds` 计算 baseline，
 *   但不同 Android 版本 / Skia 版本对同一 glyph 的 `bounds.top` / `bounds.bottom`
 *   会因 hinting、`SUBPIXEL_TEXT_FLAG` 等差异而差 1~2 像素，导致「加号」在不同机型
 *   上纵向偏移 2~4dp（用户 2026-09-26 反馈：其他机型加号偏下）。改走矢量与
 *   [MicrophoneVectorIcon] / [MeloXSymbol.Settings] 同一条兜底路径，跨设备一致。
 *
 * 尺寸刻意不跟随调用方的 Box：调用方给的 `Modifier.size(20.dp)` 只是**占位**，
 *   字号仍是 24.sp；本矢量按同样的字体度量换算，任何 `iconSize` 下都还原成与
 *   原字形**同墨迹尺寸**的矢量（默认 24.sp ⇒ 25.37dp），换成矢量不会被压扁。
 *
 * ⚠ alpha 走 [androidx.compose.ui.draw.alpha] 而不是带 alpha 的 tint（与 mic 一致）：
 *   单路径 fill 本身不会双重混合，但一旦将来把两条棒拆成两条 path，逐路径施加的
 *   ColorFilter.tint 会在叠合处二次混合出深斑；图层级 alpha 免疫这个问题。
 */
@Composable
private fun PlusVectorIcon(
    modifier: Modifier,
    color: Color,
    iconSize: TextUnit,
    contentDescription: String?,
) {
    val density = LocalDensity.current
    val renderSize = remember(density, iconSize) {
        val emPx = with(density) { iconSize.toPx() }
        with(density) { (emPx * PLUS_INK_UNITS / PLUS_UPM * PLUS_VIEWPORT / PLUS_INK_H).toDp() }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(R.drawable.ic_melox_plus),
            contentDescription = contentDescription,
            // 同 mic：requiredSize 而非 size，避免被父 20dp 图标盒压扁。
            modifier = Modifier.requiredSize(renderSize).alpha(color.alpha),
            tint = color.copy(alpha = 1f),
        )
    }
}

/**
 * 播放页收藏按钮星形。两个子集字体都没有 star 字形，所以这里用手绘矢量五角星兜底
 * （与 mic / plus 同一条品牌矢量路径）：
 *   - [MeloXSymbolVariant.Regular] → 描边（未收藏）
 *   - [MeloXSymbolVariant.Fill]    → 实心（已收藏）
 *
 * 内凹比 0.40 取自示意图量取的实体/内点半径比；星形外缘占满调用方给的图标盒
 * （与 ellipsis 同样 22.dp），保证两个按钮视觉重量一致（用户要求“协调好大小”）。
 *
 * ⚠ alpha 走图层级 [androidx.compose.ui.draw.alpha] 而不是带 alpha 的 tint，
 *   与 mic / plus 一致：单路径 fill 不会双重混合，但描边在轮廓叠合处若用逐路径
 *   tint 会二次混合出深斑；图层级 alpha 免疫该问题。
 */
@Composable
private fun StarVectorIcon(
    modifier: Modifier,
    color: Color,
    iconSize: TextUnit,
    contentDescription: String?,
    variant: MeloXSymbolVariant,
) {
    // ★ 2026-10-25：**改为由 iconSize 决定墨迹尺寸**（原先只看盒子 `min(w,h)`）。
    //   原实现 `outer = min(w,h)/2 * 0.92` 意味着"墨迹 = 调用方盒子"，而 SF 字形
    //   是按 iconSize(sp) 画的 —— 同一个 MeloXSymbolIcon 下两条口径必然对不上
    //   （这正是用户说的"范围不一样"）。现在统一走 mic/plus 那条**字体度量换算**：
    //   星形墨迹外接圆直径取 iconSize 的 0.92（≈ SF 字形 0.98 em 的视觉当量），
    //   再叠加 `meloXIconDrawingScale()` 的全局缩放，与 SF 路径同源。
    val density = LocalDensity.current
    val renderSize = remember(density, iconSize) {
        with(density) { (iconSize.toPx() * 0.92f).toDp() }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                .requiredSize(renderSize)
                .alpha(color.alpha)
                .then(
                    if (contentDescription != null) {
                        Modifier.semantics(mergeDescendants = true) {
                            this.contentDescription = contentDescription
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = min(size.width, size.height) / 2f * 0.92f
        val innerRatio = 0.40f
        val strokeW = outer * 0.16f
        // 描边态沿路径中心线绘制，若中心线取 outer，外缘会比实心态多出 strokeW/2。
        // 这里把描边态的路径内缩半个描边宽，使外缘恰好落在 outer 上，
        // 两种态外轮廓半径一致 → 实心星与描边星视觉大小相同。
        val drawOuter = if (variant == MeloXSymbolVariant.Fill) outer else outer - strokeW / 2f
        val inner = drawOuter * innerRatio
        val path = Path().apply {
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) drawOuter else inner
                val angle = (-Math.PI / 2.0 + i * Math.PI / 5.0).toFloat()
                val x = cx + r * cos(angle)
                val y = cy + r * sin(angle)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(
            path = path,
            color = color.copy(alpha = 1f),
            style = if (variant == MeloXSymbolVariant.Fill) {
                Fill
            } else {
                Stroke(
                    width = strokeW,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
            },
        )
        }
    }
}

@Composable
fun MeloXPlaybackModeGlyph(
    symbol: MeloXSymbol,
    size: Dp,
    modifier: Modifier = Modifier,
    color: Color,
) {
    val glyph = when (symbol) {
        MeloXSymbol.Shuffle -> 0xe043
        MeloXSymbol.RepeatOne -> 0xe041
        MeloXSymbol.HeartPulse -> 0xe87d
        MeloXSymbol.Infinity -> 0xeb3d
        else -> 0xe040
    }
    val pixels = with(LocalDensity.current) { size.toSp() }
    SfGlyphIcon(glyph, modifier.size(size), color, pixels, null, FontWeight.Normal)
}

/**
 * 三个播放模式字形在 SF 字体里的 ink 宽度（字体单位 / upm）。矢量按「max-span = size」
 * 归一化，故 `iconSize` 要乘上该系数才能还原成与原字体字形**同光学尺寸**的矢量。
 */
private val MeloXPlaybackModeInkEm = mapOf(
    MeloXSymbol.Shuffle to 2298f / 2048f,
    MeloXSymbol.Repeat to 2134f / 2048f,
    MeloXSymbol.RepeatOne to 2139f / 2048f,
)

/**
 * [MeloXSymbolIcon] 里 [MeloXSymbol.Repeat] / [MeloXSymbol.RepeatOne] 的矢量兜底：
 * 用 [MeloXPlaybackModeGlyph] 渲染，尺寸按 SF 字体度量换算（**不跟随调用方 Box**，
 * 与 Mic / Plus 同一惯用法），任何 `iconSize` 下都与原字体字形同尺寸。
 *
 * ⚠ alpha 走图层级 [androidx.compose.ui.draw.alpha] 而非带 alpha 的 tint，避免多轮廓
 *   填充在重叠处二次混合出深斑（与 mic / plus / star / kebab 一致）。
 */
@Composable
private fun PlaybackModeVectorIcon(
    symbol: MeloXSymbol,
    modifier: Modifier,
    color: Color,
    iconSize: TextUnit,
    contentDescription: String?,
) {
    val density = LocalDensity.current
    val inkEm = MeloXPlaybackModeInkEm[symbol] ?: 1f
    val renderSize = remember(density, iconSize, inkEm) {
        with(density) { (iconSize.toPx() * inkEm).toDp() }
    }
    Box(
        modifier = modifier
            .alpha(color.alpha)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        this.contentDescription = contentDescription
                    }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        MeloXPlaybackModeGlyph(
            symbol = symbol,
            size = renderSize,
            color = color.copy(alpha = 1f),
        )
    }
}

/**
 * Apple Music-style search affordance: the magnifier and back arrow share one
 * 300ms path-like transition instead of abruptly replacing the glyph.
 */
@Composable
fun MeloXSearchBackMorphIcon(
    focused: Boolean,
    modifier: Modifier = Modifier,
    color: Color,
    contentDescription: String? = null,
) {
    AnimatedContent(
        targetState = focused,
        transitionSpec = {
            fadeIn(tween(MeloXMotion.IconEnterMillis)) togetherWith
                fadeOut(tween(MeloXMotion.IconExitMillis))
        },
        modifier = modifier,
        label = "search-back-sf-transition",
    ) { isFocused ->
        MeloXSymbolIcon(
            symbol = if (isFocused) MeloXSymbol.ChevronLeft else MeloXSymbol.Search,
            modifier = Modifier,
            color = color,
            iconSize = 24.sp,
            contentDescription = contentDescription,
        )
    }
}

/**
 * **SF 子集字体的进程级 Typeface 缓存**（按 weight，2026-10-14 卡顿修复，源自第三方
 * 0.6.4-jank-fix 包的 F1）。
 *
 * ### 为什么加
 * 原实现里每个 `SfGlyphIcon` 调用点各自
 * `remember(context, weight) { ResourcesCompat.getFont(...); Typeface.create(...) }`
 * —— `remember` 是**每调用点一份**的，一屏 20 个 SF 图标 = 首帧上执行 20 次
 * `getFont`（`TypefaceCompat.findFromCache` 查找 + 首次真实读资源）+ 20 次
 * `Typeface.create`（native 调用）。这些全部压在首帧主线程上，而页面推入转场
 * （`Theme.MeloX.Page` 原生 Activity 转场）恰好在等这一帧。
 *
 * 改后：进程内每个 weight 只做一次真实加载，其余全是 map 查找（微秒级）。
 * **渲染行为逐像素不变** —— 同一个字体文件、同一个 weight、Paint 参数原样。
 *
 * ⚠ `internal` 而非 `private`：播放页核心按钮（`SceneCupertinoGlyph` 的歌词镂空路径，
 * `MeloXNowPlayingCoreControls`）有同一份同步加载代码，同样要走本缓存。
 */
internal object MeloSfTypefaceCache {
    private val lock = Any()
    private val cache = HashMap<Int, android.graphics.Typeface>()

    // Google Material Icons Round, Apache-2.0.
    fun obtain(
        context: android.content.Context,
        weight: Int,
        subsetOnly: Boolean = false,
    ): android.graphics.Typeface? {
        val key = weight or if (subsetOnly) 0x10000 else 0
        synchronized(lock) { cache[key]?.let { return it } }

        // four newer symbols missing from that font use the old subset.
        val font = androidx.core.content.res.ResourcesCompat.getFont(
            context,
            R.font.material_icons_round,
        ) ?: return null
        val typeface = android.graphics.Typeface.create(font, weight)
        synchronized(lock) { cache.putIfAbsent(key, typeface) }
        return typeface
    }
}

/**
 * 「更多」横向三点 `…` 的手绘矢量兜底（与 mic / plus / star 同一条品牌矢量路径）。
 *
 * 动机：原本 `MoreVertical` 落到 [SfGlyphIcon] 渲染 `ellipsis`（0x100360）字形，
 *   而该字形在不同 Android / Skia 版本下对同一 glyph 的 `getTextBounds` 因
 *   hinting、`SUBPIXEL_TEXT_FLAG` 差 1~2px，导致省略号三点被算得参差错位
 *   （issue #76 截图里「三点错位」即此）。改走矢量，彻底脱离字体度量，跨设备一致。
 *
 * ⚠ **保持横向 `…` 形态，不改成竖向**：原版落到 `ellipsis`（0x100360）横向省略号，
 *   用户机型（vivo）上本就显示为横向三点、且视为「正常」；问题只在部分机型三点被
 *   算得参差，故矢量必须沿用横向排布，只把三点画整齐。
 *
 * 三个实心圆横向等距排列、垂直居中，尺寸随调用方 Box 自适应（不依赖任何字体度量）：
 *   - 圆点半径 = min(w,h) × 0.10
 *   - 左右两点到中心的偏移 = min(w,h) × 0.30 ⇒ 三点跨度约 0.80·min，上下留白约 0.10·min
 *
 * ⚠ alpha 走图层级 [androidx.compose.ui.draw.alpha] 而非带 alpha 的 tint（与
 *   mic / plus / star 一致）：单色 fill 不会被双重混合，但仍统一此惯用法。
 */
@Composable
internal fun HeartPulseVectorIcon(
    modifier: Modifier,
    color: Color,
    contentDescription: String?,
) {
    Canvas(
        modifier = modifier
            .alpha(color.alpha)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        this.contentDescription = contentDescription
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        val m = min(size.width, size.height)
        val stroke = m * 0.075f
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = 1f).toArgb()
            this.style = android.graphics.Paint.Style.STROKE
            this.strokeWidth = stroke
            this.strokeJoin = android.graphics.Paint.Join.ROUND
            this.strokeCap = android.graphics.Paint.Cap.ROUND
        }
        drawIntoCanvas { canvas ->
            val nx = { x: Float -> x * size.width }
            val ny = { y: Float -> y * size.height }
            // 心形轮廓
            val heart = android.graphics.Path().apply {
                moveTo(nx(0.5f), ny(0.34f))
                cubicTo(nx(0.5f), ny(0.22f), nx(0.30f), ny(0.12f), nx(0.16f), ny(0.24f))
                cubicTo(nx(0.02f), ny(0.36f), nx(0.04f), ny(0.56f), nx(0.20f), ny(0.68f))
                cubicTo(nx(0.32f), ny(0.77f), nx(0.44f), ny(0.84f), nx(0.5f), ny(0.90f))
                cubicTo(nx(0.56f), ny(0.84f), nx(0.68f), ny(0.77f), nx(0.80f), ny(0.68f))
                cubicTo(nx(0.96f), ny(0.56f), nx(0.98f), ny(0.36f), nx(0.84f), ny(0.24f))
                cubicTo(nx(0.70f), ny(0.12f), nx(0.5f), ny(0.22f), nx(0.5f), ny(0.34f))
                close()
            }
            canvas.nativeCanvas.drawPath(heart, paint)
            // 贯穿的心跳线（ECG）：独立细笔 + 压低振幅 + 圆滑转角。
            // 小尺寸（队列按钮 ~20dp）下生硬折角与深尖峰会糊成一团，故：
            //   ① 笔触取轮廓的 0.72 倍，与轮廓拉开层次；
            //   ② 振幅压到中线 ±0.08（R 峰 0.44 / S 谷 0.60），不再是纵贯心形的深 V；
            //   ③ 全部 quadTo 圆角过渡，单 Path 连续无断点，首尾贴心形内缘。
            val ecgStroke = stroke * 0.72f
            val ecgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color.copy(alpha = 1f).toArgb()
                this.style = android.graphics.Paint.Style.STROKE
                this.strokeWidth = ecgStroke
                this.strokeJoin = android.graphics.Paint.Join.ROUND
                this.strokeCap = android.graphics.Paint.Cap.ROUND
            }
            val ecg = android.graphics.Path().apply {
                moveTo(nx(0.10f), ny(0.52f))
                lineTo(nx(0.38f), ny(0.52f))
                quadTo(nx(0.44f), ny(0.50f), nx(0.49f), ny(0.52f))
                lineTo(nx(0.55f), ny(0.52f))
                quadTo(nx(0.58f), ny(0.44f), nx(0.61f), ny(0.52f))
                quadTo(nx(0.64f), ny(0.60f), nx(0.67f), ny(0.52f))
                lineTo(nx(0.72f), ny(0.52f))
                quadTo(nx(0.76f), ny(0.49f), nx(0.80f), ny(0.52f))
                lineTo(nx(0.90f), ny(0.52f))
            }
            canvas.nativeCanvas.drawPath(ecg, ecgPaint)
        }
    }
}

@Composable
private fun MoreVerticalVectorIcon(
    modifier: Modifier,
    color: Color,
    contentDescription: String?,
) {
    Canvas(
        modifier = modifier
            .alpha(color.alpha)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        this.contentDescription = contentDescription
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        val m = min(size.width, size.height)
        val dotR = m * 0.10f
        val gap = m * 0.30f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = 1f).toArgb()
        }
        drawIntoCanvas { canvas ->
            for (dx in listOf(-gap, 0f, gap)) {
                canvas.nativeCanvas.drawCircle(cx + dx, cy, dotR, paint)
            }
        }
    }
}

@Composable
private fun SfGlyphIcon(
    codePoint: Int,
    modifier: Modifier,
    color: Color,
    iconSize: TextUnit,
    contentDescription: String?,
    weight: FontWeight,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val subsetOnly = codePoint in MeloSfSubsetOnlyCodePoints
    val paintTypeface = remember(context, weight, subsetOnly) {
        try {
            MeloSfTypefaceCache.obtain(context, weight.weight, subsetOnly)
        } catch (_: android.content.res.Resources.NotFoundException) {
            null
        }
    }
    val glyph = remember(paintTypeface, codePoint) {
        if (paintTypeface == null) "?" else String(Character.toChars(codePoint))
    }
    // Stable per-icon objects: animated tints and scrolling only need a draw.
    // Keep the font's default glyph set, without the oversized ss16 alternates.
    val pixels = with(density) { (iconSize.value * MeloXSfGlyphScale).sp.toPx() }
    val paint = remember(paintTypeface, pixels) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = paintTypeface
            textSize = pixels
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    val bounds = remember(paint, glyph) {
        android.graphics.Rect().also { paint.getTextBounds(glyph, 0, glyph.length, it) }
    }
    androidx.compose.foundation.Canvas(
        modifier = modifier.semantics { contentDescription?.let { this.contentDescription = it } },
    ) {
        drawIntoCanvas { canvas ->
            paint.color = color.toArgb()
            val x = size.width / 2f - (bounds.left + bounds.right) / 2f
            val baseline = size.height / 2f - (bounds.top + bounds.bottom) / 2f
            canvas.nativeCanvas.drawText(glyph, x, baseline, paint)
        }
    }
}

@Composable
fun MeloXActionIcon(
    token: String,
    modifier: Modifier = Modifier,
    color: Color,
    enabled: Boolean = true,
    contentDescription: String? = null,
    // ★ SF 字形是按字号渲染的，`Modifier.size(...)` 只是占位框、不裁剪溢出墨迹。
    //   默认 24.sp 对「墨迹近乎满 em」的字形（Share / Plus / 方框类）会溢出到
    //   ~26dp 高 —— 放在 30dp 圆底按钮里就会把圆底顶满。需要贴合框时显式调小。
    iconSize: TextUnit = 24.sp,
) {
    val symbol = when (token) {
        "▷" -> MeloXSymbol.Next
        "◷" -> MeloXSymbol.Clock
        "+", "＋" -> MeloXSymbol.Plus
        "↓×" -> MeloXSymbol.Download
        "↗" -> MeloXSymbol.Share
        "✉" -> MeloXSymbol.Mail
        "◎", "◌" -> MeloXSymbol.Message
        "i", "#" -> MeloXSymbol.Info
        "♡", "♥" -> MeloXSymbol.Heart
        "▣", "⇥", "♬" -> MeloXSymbol.List
        "✓" -> MeloXSymbol.Check
        "○" -> MeloXSymbol.Circle
        "♫", "♬" -> MeloXSymbol.MusicNote
        "✦" -> MeloXSymbol.Sparkles
        "❞" -> MeloXSymbol.Quote
        "▣" -> MeloXSymbol.Devices
        "▱" -> MeloXSymbol.Landscape
        "▤" -> MeloXSymbol.PictureInPicture
        "☷", "▦", "▥" -> MeloXSymbol.Apps
        "⌁" -> MeloXSymbol.Microphone
        "▰" -> MeloXSymbol.Storage
        "⚙" -> MeloXSymbol.Settings
        "ⓘ" -> MeloXSymbol.Info
        "⌘" -> MeloXSymbol.Bug
        "↑" -> MeloXSymbol.ArrowUp
        "↓" -> MeloXSymbol.Download
        "‹" -> MeloXSymbol.ChevronLeft
        "›" -> MeloXSymbol.ChevronRight
        "•••", "…" -> MeloXSymbol.Ellipsis
        "×" -> MeloXSymbol.Xmark
        "♪" -> MeloXSymbol.MusicNote
        "↻" -> MeloXSymbol.Refresh
        else -> MeloXSymbol.Unknown
    }
    val semanticLabel = contentDescription ?: when (symbol) {
        MeloXSymbol.Clock -> "历史记录"
        MeloXSymbol.Plus -> "添加"
        MeloXSymbol.Download -> "下载"
        MeloXSymbol.Share -> "分享"
        MeloXSymbol.Mail -> "私信"
        MeloXSymbol.Message -> "消息"
        MeloXSymbol.Info -> "信息"
        MeloXSymbol.Heart -> "收藏"
        MeloXSymbol.Star -> "收藏"
        MeloXSymbol.List -> "列表"
        MeloXSymbol.Check -> "完成"
        MeloXSymbol.MusicNote -> "音乐"
        MeloXSymbol.Sparkles -> "智能功能"
        MeloXSymbol.Quote -> "引用"
        MeloXSymbol.Devices -> "设备"
        MeloXSymbol.Landscape -> "横屏"
        MeloXSymbol.PictureInPicture -> "画中画"
        MeloXSymbol.Apps -> "页面布局"
        MeloXSymbol.Microphone -> "听歌识曲"
        MeloXSymbol.Storage -> "存储"
        MeloXSymbol.Cloud -> "云盘"
        MeloXSymbol.Settings -> "设置"
        MeloXSymbol.Bug -> "诊断"
        MeloXSymbol.Play -> "播放"
        MeloXSymbol.Pause -> "暂停"
        MeloXSymbol.Previous -> "上一首"
        MeloXSymbol.Next -> "下一首"
        MeloXSymbol.Shuffle -> "随机播放"
        MeloXSymbol.Repeat -> "重复播放"
        MeloXSymbol.Volume -> "音量"
        MeloXSymbol.Queue -> "播放队列"
        MeloXSymbol.MoreVertical -> "更多操作"
        MeloXSymbol.Circle -> "未选择"
        MeloXSymbol.CheckCircle -> "已选择"
        MeloXSymbol.ArrowUp -> "上移"
        MeloXSymbol.ArrowDown -> "下移"
        MeloXSymbol.ChevronLeft -> "返回"
        MeloXSymbol.ChevronRight -> "打开"
        MeloXSymbol.ChevronUpDown -> "选择选项"
        MeloXSymbol.Ellipsis -> "更多操作"
        MeloXSymbol.Xmark -> "关闭"
        MeloXSymbol.Refresh -> "刷新"
        MeloXSymbol.Unknown -> "未知操作图标 $token"
        else -> symbol.sfSymbolName
    }
    MeloXSymbolIcon(
        symbol = symbol,
        modifier = modifier,
        color = color.copy(alpha = if (enabled) color.alpha else color.alpha * 0.38f),
        variant = if (token == "♥") MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular,
        iconSize = iconSize,
        contentDescription = semanticLabel,
    )
}
