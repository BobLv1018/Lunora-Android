package com.lladlam.melox.ui.settings

import kotlin.math.roundToInt

import com.lladlam.melox.ui.onUiFailure

import com.lladlam.melox.core.plugin.PluginUiSlot
import com.lladlam.melox.ui.plugin.PluginUiEntries
import com.lladlam.melox.ui.plugin.hasPluginUiEntries
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.zIndex
import com.lladlam.melox.ui.meloXCardEnterTransition
import com.lladlam.melox.ui.meloXCardExitTransition
import com.lladlam.melox.ui.meloXCardPressScale
import com.lladlam.melox.ui.meloXContainerTransform
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.meloXSkipToLookaheadSize
import com.lladlam.melox.ui.MeloXInterruptiblePage
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.animation.MeloXPageSpec
import com.lladlam.melox.ui.MeloXInterruptiblePage
import com.lladlam.melox.ui.meloXPageRecede
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.compose.AsyncImage
import com.lladlam.melox.ui.discovery.LocalWelcomeAvatar
import com.lladlam.melox.ui.discovery.SettingsAvatar
import com.lladlam.melox.ui.account.AvatarMembership
import com.lladlam.melox.ui.provider.MusicServiceIcon
import com.lladlam.melox.ui.discovery.WelcomeProfile
import com.lladlam.melox.R
import com.lladlam.melox.ui.player.headset.HeadsetButtons
import com.lladlam.melox.ui.player.headset.LocalHeadsets
import com.lladlam.melox.ui.player.headset.ProductMotion
import com.lladlam.melox.ui.player.headset.ProductOverlay
import com.lladlam.melox.ui.player.headset.rememberConnectedHeadsets
import com.lladlam.melox.BuildConfig
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.provider.bilibili.BilibiliPlaybackAssociationStore
import com.lladlam.melox.core.music.provider.PlaybackAccountSlot
import com.lladlam.melox.core.music.provider.PlaybackAccountStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.tabLabel
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.availableRootTabs
import com.lladlam.melox.core.music.model.MusicPlaylistSummary
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.MeloXUnifiedFavorites
import com.lladlam.melox.core.music.provider.ProviderAccountManager
import com.lladlam.melox.core.music.provider.UserLibraryCapability
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.ui.onboarding.OnboardingReentryBus
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.onboarding.LanyinPerformance
import com.lladlam.melox.ui.player.PLAYER_HAPTIC_FEEDBACK_KEY
import com.lladlam.melox.core.provider.kugou.KugouSessionStore
import com.lladlam.melox.ui.account.QQMusicLoginScreen
import com.lladlam.melox.ui.account.KugouLoginScreen
import com.lladlam.melox.ui.account.MeloXNeteaseLoginActivity
import com.lladlam.melox.ui.account.NeteaseLoginScreen
import com.lladlam.melox.ui.account.BilibiliLoginScreen
import com.lladlam.melox.ui.account.SpotifyLoginScreen
import com.lladlam.melox.ui.account.YouTubeLoginScreen
import com.lladlam.melox.ui.account.QishuiLoginScreen
import com.lladlam.melox.playback.ProviderPlaybackQualityRuntime
import com.lladlam.melox.playback.CrossProviderPlaybackPreferences
import com.lladlam.melox.core.audio.MusicQuality
import com.lladlam.melox.core.audio.MusicQualityPreferences
import com.lladlam.melox.core.download.MeloXDownloadStore
import com.lladlam.melox.core.network.MeloXMessageContact
import com.lladlam.melox.core.network.MeloXPrivateMessage
import com.lladlam.melox.core.network.NeteaseMusicOperationsClient
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.core.network.MeloXHttpClient
import com.lladlam.melox.core.network.MeloXGitHubRouting
import com.lladlam.melox.core.network.MeloXGitHubSource
import com.lladlam.melox.core.network.parseNeteaseListenTogetherInvitation
import com.lladlam.melox.core.recommendation.LocalAnalysisStage
import com.lladlam.melox.core.recommendation.LocalRecommendationEngine
import com.lladlam.melox.core.recommendation.LocalRecommendationStore
import com.lladlam.melox.core.recognition.SongRecognitionClient
import com.lladlam.melox.core.recognition.LocalRecognitionModel
import com.lladlam.melox.core.recognition.SongRecognitionResult
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.playback.MeloXAutoMixFadeCurve
import com.lladlam.melox.playback.MeloXAutoMixFallback
import com.lladlam.melox.playback.MeloXAutoMixMode
import com.lladlam.melox.playback.MeloXAutoMixSettings
import com.lladlam.melox.playback.MeloXEqualizerController
import com.lladlam.melox.playback.MeloXPlaybackModePreferences
import com.lladlam.melox.playback.MeloXAudioAnalysisPreferences
import com.lladlam.melox.playback.MeloXPlaybackService
import com.lladlam.melox.playback.LyricNotificationAccess
import com.lladlam.melox.playback.REAR_LYRICS_SETTING
import com.lladlam.melox.playback.supportsXiaomiRearLyrics
import com.lladlam.melox.playback.MeloXMediaCache
import com.lladlam.melox.playback.MeloXListenTogetherCoordinator
import com.lladlam.melox.platform.floating.MeloXFloatingLyricsService
import com.lladlam.melox.platform.xiaomi.HyperOsFocusBridge
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.MeloXPinkCat
import com.lladlam.melox.ui.hotStringResource
import com.lladlam.melox.ui.hotText
import com.lladlam.melox.ui.glass.MeloXActionIcon
import com.lladlam.melox.ui.glass.MeloXGlassTextField
import com.lladlam.melox.ui.glass.MeloXGlassDialog
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.glass.MeloXGlassToggle
import com.lladlam.melox.ui.glass.MeloXLiquidSlider
import com.lladlam.melox.ui.glass.MeloXSettingsDropdown
import com.lladlam.melox.ui.glass.MeloXShapes
import com.lladlam.melox.ui.glass.MeloXTypography
import com.lladlam.melox.ui.glass.MeloXIosGroupedList
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.glass.MeloXIosTopBar
import com.lladlam.melox.ui.glass.MeloXPinnedListPage
import com.lladlam.melox.ui.layout.rememberMeloXStableStatusBarHeight
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSymbolVariant
import com.lladlam.melox.ui.glass.MeloXSystemColors
import com.lladlam.melox.ui.glass.meloXContentSurface
import com.lladlam.melox.ui.glass.meloXLiquidButton
import com.lladlam.melox.ui.legal.MELOX_LEGAL_VERSION
import com.lladlam.melox.ui.legal.MeloXLegalDocument
import com.lladlam.melox.ui.legal.MeloXLegalDocumentDialog
import com.lladlam.melox.ui.legal.MeloXLegalLinks
import com.lladlam.melox.core.remoteconfig.MeloXRemoteConfigRuntime
import com.lladlam.melox.lan.MeloXLanPermissions
import com.lladlam.melox.lan.MeloXLanRuntime
import com.lladlam.melox.core.remoteconfig.MeloXRemoteConfigSource
import com.lladlam.melox.core.remoteconfig.MeloXRemoteConfigConsent
import com.lladlam.melox.ui.legal.MeloXCloudControlConsentDialog
import java.io.File
import java.text.DateFormat
import java.util.Date
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import com.lladlam.melox.ui.theme.MeloXOnDemandFont
import com.lladlam.melox.ui.theme.MeloXFontPolicy

// ⚠ 必须 public：`MeloXSettingsDetailActivity.launch(context, route, source)` 是 public 的
//   Activity 入口，签名里出现 internal 类型会直接编译不过（public 函数暴露 internal 类型）。
enum class SettingsRoute(private val fallbackTitle: String, private val titleRes: Int = 0) {
    Playback("播放", R.string.settings_route_playback),
    Lan("局域网秒播"),
    PlayerAppearance("外观", R.string.settings_route_appearance),
    Lyrics("歌词", R.string.settings_route_lyrics),
    SystemPlayback("系统歌词显示", R.string.settings_route_system_playback),
    SkylineLyrics("全屏天际歌词", R.string.settings_route_skyline),
    FloatingLyrics("悬浮窗歌词", R.string.settings_route_floating),
    Plugins("音乐源插件"),
    Blocklist("屏蔽管理"),
    Recognition("听歌识曲", R.string.settings_route_recognition),
    Messages("私信与站内分享", R.string.settings_route_messages),
    ListenTogether("一起听", R.string.settings_route_listen_together),
    KugouLiteVip("签到领会员"),
    Content("内容", R.string.settings_route_content),
    Storage("存储管理", R.string.settings_route_storage),
    TabLayout("页面与标签栏", R.string.settings_route_tabs),
    TabHome("首页", R.string.tab_home),
    TabMine("我的"),
    TabPlayer("播放器"),
    TabBottom("底部 Tab"),
    General("通用", R.string.settings_route_general),
    RemoteConfig("远程兼容性配置", R.string.settings_route_remote_config),
    About("关于 Lunora", R.string.settings_route_about),
    Legal("隐私政策与免责声明", R.string.settings_route_legal),
    Privacy("隐私与本地算法", R.string.settings_route_privacy),
    Developer("应用日志", R.string.settings_route_developer),
    Experimental("测试功能尝鲜", R.string.settings_route_experimental),
    DailyHistory("历史日推", R.string.settings_route_daily_history);

    val title: String
        @Composable get() = if (titleRes == 0) fallbackTitle else stringResource(titleRes)
}

private data class SettingsItem(
    val route: SettingsRoute,
    val subtitle: String,
    val symbol: String,
    val keywords: String,
)

private data class SettingsSection(val title: String, val items: List<SettingsItem>)

private val SettingsSections = listOf(
    SettingsSection("应用", listOf(
        SettingsItem(SettingsRoute.General, "配置迁移、语言、主题与启动行为", "⚙", "导入配置 导出配置 配置迁移 备份 恢复 import export backup 语言 language 歌词语言 lyrics language 简体 繁體 English 日本語 한국어 Türkçe 主题 主题色 accent 浅色 深色 跟随系统 默认页面 剪贴板 分屏 split screen 双栏 底部栏 导航栏 迷你播放器 miniplayer 左下 右下 左边 右边 左上 右上"),
        SettingsItem(SettingsRoute.PlayerAppearance, "唱片、背景与动画", "✦", "模糊 色彩 饱和度 封面 自动锁屏 黑胶 唱片 旋转 玻璃 液态 柔光 折射 磨砂 遮罩 深色 浅色 播放器布局 自定义图片 应用图标 快捷方式 系统图标 桌面图标"),
        SettingsItem(SettingsRoute.Content, "地区、歌单信息和发现内容", "▦", "华语 欧美 韩国 日本 播放量 内容"),
        SettingsItem(SettingsRoute.Playback, "音质、音频输出与自动混音", "♫", "高品质 无损 上一首 页面记忆 心动模式 AutoMix 无缝过渡 单曲循环 交叉淡化 播放 音频输出 耳机 蓝牙 设备信息 降噪 AudioTrack OpenSL ES AAudio Direct"),
        SettingsItem(SettingsRoute.Lan, "附近设备、投放与配对", "◎", "局域网 秒播 妙播 小米 小爱音箱 MiPlay DLNA 投屏 投放 音箱 接力 一起听 PIN 端口 设备 IP 配对"),
        SettingsItem(SettingsRoute.Lyrics, "本曲歌词、逐字、翻译与歌词交互", "❞", "本曲歌词 词源 歌词来源 歌词搜索来源 时间微调 校准 提前 延后 偏移 Apple Music EVA 文字PV 字体 YRC 翻译 罗马音 歌词 非当前歌词模糊 远近模糊 景深 blur"),
        SettingsItem(SettingsRoute.Storage, "空间统计、下载与缓存清理", "▰", "下载 存储 缓存 清理 数据库"),
    )),
    SettingsSection("扩展", listOf(
        SettingsItem(SettingsRoute.Recognition, "麦克风、系统音频与本机模型训练", "⌁", "听歌识曲 麦克风 指纹 Shazam 持续识别 本地模型 训练 离线识曲"),
        SettingsItem(SettingsRoute.Messages, "联系人、会话历史与文字私信", "✉", "私信 联系人 会话 分享 网易云"),
        SettingsItem(SettingsRoute.ListenTogether, "创建、加入和管理网易云一起听房间", "◎", "一起听 房间 邀请 同步"),
        SettingsItem(SettingsRoute.KugouLiteVip, "酷狗概念版每日签到与会员领取", "✦", "酷狗 概念版 签到 领取 会员 VIP 畅听"),
        SettingsItem(SettingsRoute.TabLayout, "首页、我的、播放器与底部 Tab", "▥", "首页 主页 天气 城市 问候 气温 温度 预报 标签栏 数量 默认进入 启动 上次停留 开屏 时长 排序 推荐 歌单 历史 播客 广播 云盘 最近播放 下载 功能模块 贴底 胶囊 QQ 音乐 网易云音乐 导航栏 服务主页 播放器 触感"),
    )),
    SettingsSection("历史", listOf(
        SettingsItem(SettingsRoute.DailyHistory, "自动归档每天查看的每日推荐，可按日期回看", "◷", "历史 日推 每日推荐 归档 日历 回看 记录 history daily archive calendar"),
    )),
    SettingsSection("关于", listOf(
        SettingsItem(SettingsRoute.RemoteConfig, "签名配置状态、平台熔断声明与本地缓存", "⌁", "远程 配置 云控 签名 熔断 兼容 GitHub"),
        SettingsItem(SettingsRoute.About, "功能指南、版本与开源致谢", "ⓘ", "Lunora 应用介绍 功能介绍 使用说明 帮助 教程 功能大全 指南 guide features help GitHub 开源 许可"),
        SettingsItem(SettingsRoute.Legal, "查看隐私政策、免责声明与同意版本", "▤", "隐私 政策 免责声明 法律 条款 数据"),
        SettingsItem(SettingsRoute.Developer, "汇总并查看实时应用日志", "⌘", "开发者 调试 日志 实时 正常 警告 错误 崩溃 log"),
        SettingsItem(SettingsRoute.Experimental, "预览尚未稳定的新功能", "✦", "实验 测试 歌词 强绑定"),
    )),
)

/**
 * 设置**主页**（列表 + 搜索）。
 *
 * ⚠⚠ 2026-10-02：详情页**不再**在这里以覆盖层形式推出，改成启动
 * [MeloXSettingsDetailActivity]（真实 Activity）⇒ 整页推入/退回的转场由平台负责。
 * 原先那套（`MeloXInterruptiblePage` + `AnimatedContent` 弹簧位移 + `meloXPageRecede`
 * 让列表页退让 + 自研 `PredictiveBackHandler` + 延后一帧可见）**整块删掉**，原因见
 * `ui/MeloXPageTransitions.kt` 里 `MeloXPageHost` 的说明：应用内重放系统已经做得更好的事，
 * 结果是转场被组合/绘制帧牵连，快速连续打断必然顿挫。
 *
 * ⚠ 深链（原来靠 `initialRouteRequest` 传进来的那些）现在同样直接启动
 * [MeloXSettingsDetailActivity]，见 `MeloXApp` 里 `settingsRouteRequest` 的两个调用点。
 */
private sealed interface SettingsInlineOverlay {
    val originKey: String
    data class Route(val route: SettingsRoute) : SettingsInlineOverlay {
        override val originKey: String get() = "settings_item_${route.name}"
    }
    data object Services : SettingsInlineOverlay {
        override val originKey: String get() = "settings_music_services"
    }
    data object Messages : SettingsInlineOverlay {
        override val originKey: String get() = "settings_item_Messages"
    }
    data class Account(val userId: Long) : SettingsInlineOverlay {
        override val originKey: String get() = "settings_account_row"
    }
    data class QQAccount(val uin: String) : SettingsInlineOverlay {
        override val originKey: String get() = "settings_account_row"
    }
}

@Composable
fun SettingsScreen(
    session: NeteaseSessionStore,
    source: MusicSource = MusicSource.Netease,
    onLogin: () -> Unit,
    onSourceSelected: (MusicSource) -> Unit = {},
    onOpenAccount: (() -> Unit)? = null,
    onOpenServices: (() -> Unit)? = null,
    onOpenMessages: (() -> Unit)? = null,
    sourceId: com.lladlam.melox.core.music.model.SourceId = com.lladlam.melox.core.music.model.SourceId.fromBuiltIn(source),
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var activeOverlay by remember { mutableStateOf<SettingsInlineOverlay?>(null) }
    var retainedOverlay by remember { mutableStateOf<SettingsInlineOverlay?>(null) }
    LaunchedEffect(activeOverlay) {
        if (activeOverlay != null) retainedOverlay = activeOverlay
    }
    // Section headers are tappable. Persist the collapsed titles in the saved
    // instance state so returning from a detail page does not expand everything.
    var collapsedSections by remember {
        mutableStateOf(MeloXSettingsPreferences.string(context, "settings_collapsed_sections", ""))
    }
    val collapsed = remember(collapsedSections) {
        collapsedSections.split('|').filter(String::isNotBlank).toSet()
    }
    // 设置主页的滚动位置：详情页现在是另一个 Activity，本组合在它盖住期间仍然存活，
    // 退回时列表位置自然保持（`rememberScrollState` 由 `rememberSaveable` 兜底）。

    LaunchedEffect(Unit) {
        MeloXSettingsPreferences.initialize(context)
        collapsedSections = MeloXSettingsPreferences.string(context, "settings_collapsed_sections", "")
    }
    LaunchedEffect(Unit) {
        if (LocalRecommendationStore.isAlgorithmEnabled(context) && LocalRecommendationStore.hasPersonalizationConsent(context)) {
            LocalRecommendationEngine.start(context)
        }
    }
    LaunchedEffect(session.cookie) {
        if (session.isLoggedIn) session.refreshProfile()
    }

    var loginRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(activeOverlay) { if (activeOverlay == null) loginRevision++ }
    val normalized = search.trim().lowercase()
    val matchesAccount = normalized.isBlank() ||
        stringResource(R.string.settings_account_keywords).contains(normalized, ignoreCase = true) ||
        stringResource(R.string.tab_services).contains(normalized, ignoreCase = true)
    val hasPluginExtensions = hasPluginUiEntries(PluginUiSlot.Extensions, normalized)
    val lyricsSearchItems = if (normalized.isBlank()) emptyList() else listOf(
        SettingsItem(SettingsRoute.SystemPlayback, stringResource(R.string.settings_route_system_playback), "▣", "系统歌词显示 通知 锁屏 system lyrics" +
            if (remember { supportsXiaomiRearLyrics(context) }) " 小米背屏歌词 沉浸式歌词 rear display" else ""),
        SettingsItem(SettingsRoute.FloatingLyrics, stringResource(R.string.settings_route_floating), "▤", "悬浮窗歌词 悬浮歌词 floating lyrics"),
    )
    val visibleSections = SettingsSections.mapNotNull { section ->
        val items = if (section.title == "应用") section.items + lyricsSearchItems else section.items
        val filtered = items.filter { item ->
            val supported = when (item.route) {
                SettingsRoute.Messages, SettingsRoute.ListenTogether -> sourceId.builtIn == MusicSource.Netease
                SettingsRoute.KugouLiteVip -> sourceId.builtIn == MusicSource.KugouLite
                else -> true
            }
            supported && (normalized.isBlank() || listOf(item.route.title, item.subtitle, item.keywords)
                .joinToString(" ").lowercase().contains(normalized))
        }
        filtered.takeIf { it.isNotEmpty() || (section.title == "扩展" && hasPluginExtensions) }?.let { SettingsSection(section.title, it) }
    }

    val statusBarTop = rememberMeloXStableStatusBarHeight()
    val welcome = LocalWelcomeAvatar.current
    val fromAvatar = welcome?.settingsOrigin != null
    val qqRevision by QQMusicSessionStore.accountRevision.collectAsState()
    val qqLoggedIn = remember(qqRevision, loginRevision, source) {
        source == MusicSource.QQMusic && QQMusicSessionStore.read(context).isLoggedIn
    }
    val accountSource = MusicSource.QQMusic.takeIf { qqLoggedIn }
        ?: welcome?.source ?: MusicSource.Netease.takeIf { session.isLoggedIn }
    val settingsList = if (fromAvatar) remember { androidx.compose.foundation.lazy.LazyListState() }
        else androidx.compose.foundation.lazy.rememberLazyListState()
    val drawerBack = com.lladlam.melox.ui.discovery.LocalDrawerSettingsBack.current
    Box(Modifier.fillMaxSize()) {
        if (drawerBack != null) com.lladlam.melox.ui.discovery.DrawerBackRow(drawerBack)
        LazyColumn(
            state = settingsList,
            modifier = Modifier.fillMaxSize().padding(top = if (drawerBack == null) 0.dp else 48.dp),
            overscrollEffect = null,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp + statusBarTop, bottom = MeloXBottomContentClearance),
        ) {
            item(key = "settings-header") {
                Column {
                    MeloXIosTopBar(
                        title = stringResource(R.string.tab_settings),
                        modifier = Modifier.padding(horizontal = 0.dp),
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    SettingsSearchField(value = search, onValueChange = { search = it })
                    Spacer(Modifier.height(20.dp))

                    if (normalized.isBlank()) {
                        SettingsSetupBanner(
                            session = session,
                            loginRevision = loginRevision,
                            onContinueSetup = { OnboardingReentryBus.request() },
                        )
                    }

                    if (matchesAccount) {
                        if (sourceId.builtIn == null) com.lladlam.melox.ui.provider.PluginServiceSection()
                        if (sourceId.builtIn != null || fromAvatar) SettingsAccountCard(
                            service = source,
                            accountSource = accountSource,
                            session = session,
                            onAccountChanged = {
                                loginRevision++
                                if (welcome != null) welcome.revision++
                            },
                            onLogin = onLogin,
                            onOpenQQAccount = { uin ->
                                val next = SettingsInlineOverlay.QQAccount(uin)
                                retainedOverlay = next
                                activeOverlay = next
                            },
                            onOpenAccount = {
                                val userId = session.profile?.userId
                                if (userId != null && userId > 0L) {
                                    val next = SettingsInlineOverlay.Account(userId)
                                    retainedOverlay = next
                                    activeOverlay = next
                                } else {
                                    (onOpenAccount ?: onLogin)()
                                }
                            },
                            onOpenServices = {
                                retainedOverlay = SettingsInlineOverlay.Services
                                activeOverlay = SettingsInlineOverlay.Services
                            },
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
            visibleSections.forEach { section ->
                item(key = "section:${section.title}") {
                    Column {
                        val sectionTitle = stringResource(when (section.title) {
                            "应用" -> R.string.settings_section_app
                            "扩展" -> R.string.settings_section_more
                            "历史" -> R.string.settings_section_history
                            else -> R.string.settings_section_about
                        })
                        val expanded = normalized.isNotBlank() || section.title !in collapsed
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val next = if (section.title in collapsed) collapsed - section.title else collapsed + section.title
                                    collapsedSections = next.joinToString("|")
                                    MeloXSettingsPreferences.setString(context, "settings_collapsed_sections", collapsedSections)
                                }
                                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                sectionTitle,
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.48f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            MeloXSymbolIcon(
                                symbol = MeloXSymbol.ChevronRight,
                                modifier = Modifier.size(18.dp).rotate(if (expanded) 90f else 0f),
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.38f),
                            )
                        }
                        if (expanded) {
                            if (section.title == "扩展") PluginUiEntries(PluginUiSlot.Extensions, filter = normalized)
                            if (section.items.isNotEmpty()) SettingsSectionCard(
                                section = section,
                            ) { selected ->
                                val next = if (selected == SettingsRoute.Messages) {
                                    SettingsInlineOverlay.Messages
                                } else {
                                    SettingsInlineOverlay.Route(selected)
                                }
                                retainedOverlay = next
                                activeOverlay = next
                            }
                            Spacer(Modifier.height(22.dp))
                        }
                    }
                }
            }
            item(key = "settings-footer") {
                Column {
                    if (visibleSections.isEmpty() && !matchesAccount) {
                        Text(
                            stringResource(R.string.settings_search_empty),
                            modifier = Modifier.padding(vertical = 36.dp),
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.48f),
                        )
                    }

                    if (normalized.isBlank()) {
                        SettingsResetCard()
                        Spacer(Modifier.height(18.dp))
                        if (accountSource == MusicSource.Netease && session.isLoggedIn) {
                            SettingsDangerButton(stringResource(R.string.provider_logout_title, MusicSource.Netease.displayName)) { session.clear() }
                        }
                    }
                }
            }
        }

        val currentOverlay = activeOverlay ?: retainedOverlay
        com.lladlam.melox.ui.MeloXInterruptiblePage(
            visible = activeOverlay != null,
            onBack = { activeOverlay = null },
            onExitFinished = { if (activeOverlay == null) retainedOverlay = null },
            modifier = Modifier.fillMaxSize().zIndex(10f),
            originKey = currentOverlay?.originKey,
            originCornerRadius = 14.dp,
        ) {
            if (currentOverlay != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    when (currentOverlay) {
                        is SettingsInlineOverlay.Services -> {
                            com.lladlam.melox.ui.provider.ProviderServicesPage(
                                onBack = { activeOverlay = null },
                                onSourceSelected = onSourceSelected,
                                session = session,
                            )
                        }
                        is SettingsInlineOverlay.Messages -> {
                            com.lladlam.melox.ui.messages.MessagesScreen(
                                onBack = { activeOverlay = null },
                            )
                        }
                        is SettingsInlineOverlay.QQAccount -> {
                            com.lladlam.melox.ui.account.QQAccountHomeScreen(currentOverlay.uin) {
                                activeOverlay = null
                            }
                        }
                        is SettingsInlineOverlay.Account -> {
                            com.lladlam.melox.ui.account.AccountHomeScreen(
                                userId = currentOverlay.userId,
                                onBack = { activeOverlay = null },
                            )
                        }
                        is SettingsInlineOverlay.Route -> {
                            SettingsDetailScreen(
                                route = currentOverlay.route,
                                source = source,
                                session = session,
                                onBack = { activeOverlay = null },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSearchField(value: String, onValueChange: (String) -> Unit) {
    MeloXGlassTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        leadingContent = {
            MeloXSymbolIcon(
                symbol = MeloXSymbol.Search,
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f),
            )
        },
        placeholder = { Text(stringResource(R.string.settings_search_placeholder), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .42f), fontSize = 16.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            lineHeight = 21.sp,
        ),
    )
}

@Composable
private fun SettingsAccountCard(
    service: MusicSource,
    accountSource: MusicSource?,
    session: NeteaseSessionStore,
    onAccountChanged: () -> Unit,
    onLogin: () -> Unit,
    onOpenQQAccount: (String) -> Unit,
    onOpenAccount: (() -> Unit)?,
    onOpenServices: (() -> Unit)?,
) {
    val accent = com.lladlam.melox.ui.theme.meloXAccent()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountManager = remember(context, session) {
        ProviderAccountManager(context, neteaseSessionStore = session)
    }

    // 平台选择弹窗 + 全屏登录覆盖层 + Jellyfin 连接对话框。
    var showLoginDialog by remember { mutableStateOf(false) }
    val openLoginDialog: () -> Unit = { showLoginDialog = true }
    var loginTarget by remember { mutableStateOf<MusicSource?>(null) }
    // Both entry points use the current main account, never the optional playback account.
    val openQQ: () -> Unit = {
        val qq = QQMusicSessionStore.read(context)
        if (qq.isLoggedIn) onOpenQQAccount(qq.uin) else loginTarget = MusicSource.QQMusic
    }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision) { if (revision > 0) onAccountChanged() }
    var showJellyfinDialog by remember { mutableStateOf(false) }

    class LoginPlatformRow(val title: String, val source: MusicSource, val loggedIn: Boolean)
    val welcome = LocalWelcomeAvatar.current
    // Only the account used by the home avatar owns the row, even with several active sessions.
    val netease = session.profile?.takeIf { accountSource == MusicSource.Netease && session.isLoggedIn }
    val portrait = netease?.let { WelcomeProfile(it.nickname, it.avatarUrl) }
        ?: welcome?.profile?.takeIf { welcome.source == accountSource }
    val scriptRevision by com.lladlam.melox.core.provider.lxuser.LxUserSourceStore.changes.collectAsState()
    val exclusiveName = remember(context, scriptRevision) {
        val store = com.lladlam.melox.core.provider.lxuser.LxUserSourceStore
        store.exclusiveId(context)?.let { id -> store.list(context).firstOrNull { it.id == id }?.metadata?.name ?: id }
    }

    Text(
        stringResource(R.string.accessibility_account),
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.48f),
    )
    MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
        MeloXIosListRow(
            modifier = Modifier.meloXMorphOrigin(
                key = "settings_account_row",
                sourceCornerRadius = 14.dp,
                pressScale = 0.985f,
            ),
            title = when {
                accountSource != null -> portrait?.name ?: accountSource.displayName
                welcome != null && portrait == null -> stringResource(R.string.settings_account_loading)
                else -> "登录音乐账号"
            },
            leading = {
                Box {
                    SettingsAvatar(portrait)
                    if (accountSource != null) AvatarMembership(accountSource)
                }
            },
            detail = accountSource?.let {
                val status = stringResource(R.string.provider_logged_in)
                if (portrait == null) status else it.displayName + " · " + status
            },
            chevronTint = accent,
            onClick = when {
                netease != null -> onOpenAccount ?: onLogin
                accountSource == MusicSource.QQMusic -> openQQ
                accountSource == MusicSource.Netease -> onOpenServices
                else -> openLoginDialog
            },
            showTopSeparator = false,
        )
        if (onOpenServices != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .meloXMorphOrigin(
                        key = "settings_music_services",
                        sourceCornerRadius = 14.dp,
                        pressScale = 0.985f,
                    ),
            ) {
                MeloXIosListRow(
                    title = stringResource(R.string.tab_services),
                    detail = exclusiveName ?: service.displayName,
                    leading = {
                        if (exclusiveName == null) MusicServiceIcon(service, Modifier.size(28.dp))
                        else MeloXSymbolIcon(MeloXSymbol.MusicNote, Modifier.size(28.dp), accent)
                    },
                    chevronTint = accent,
                    onClick = onOpenServices,
                    showTopSeparator = true,
                )
            }
        }
    }

    // ── 平台选择弹窗：8 行平台入口，网易云走既有登录回调，其余走全屏登录覆盖层 ──
    if (showLoginDialog) {
        // 登录态：网易云走 session（Compose 状态自动重组），其余音源 remember(revision) 重读磁盘。
        val qqRevision by QQMusicSessionStore.accountRevision.collectAsState()
        val dialogRows = remember(revision, session.cookie, qqRevision) {
            listOf(
                LoginPlatformRow("网易云音乐", MusicSource.Netease, session.isLoggedIn),
                LoginPlatformRow("QQ 音乐", MusicSource.QQMusic, accountManager.state(MusicSource.QQMusic).loggedIn),
                LoginPlatformRow("酷狗概念版", MusicSource.KugouLite, accountManager.state(MusicSource.KugouLite).loggedIn),
                LoginPlatformRow("Bilibili", MusicSource.Bilibili, accountManager.state(MusicSource.Bilibili).loggedIn),
                LoginPlatformRow("Spotify", MusicSource.Spotify, accountManager.state(MusicSource.Spotify).loggedIn),
                LoginPlatformRow("YouTube Music", MusicSource.YouTubeMusic, accountManager.state(MusicSource.YouTubeMusic).loggedIn),
                LoginPlatformRow("Jellyfin", MusicSource.Jellyfin, accountManager.state(MusicSource.Jellyfin).loggedIn),
                LoginPlatformRow("汽水音乐", MusicSource.Qishui, accountManager.state(MusicSource.Qishui).loggedIn),
            )
        }
        MeloXGlassDialog(visible = true, onDismiss = { showLoginDialog = false }) {
            Text("登录音乐账号", style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier.padding(top = 12.dp).height(420.dp).verticalScroll(rememberScrollState()),
            ) {
                dialogRows.forEachIndexed { index, row ->
                    MeloXIosListRow(
                        title = row.title,
                        leading = { MusicServiceIcon(row.source) },
                        detail = if (row.loggedIn) "已登录" else null,
                        onClick = {
                            showLoginDialog = false
                            when (row.source) {
                                MusicSource.Netease -> when {
                                    !session.isLoggedIn -> onLogin()
                                    session.profile != null -> (onOpenAccount ?: onLogin)()
                                    else -> onOpenServices?.invoke()
                                }
                                MusicSource.QQMusic -> openQQ()
                                MusicSource.Jellyfin -> showJellyfinDialog = true
                                else -> loginTarget = row.source
                            }
                        },
                        showTopSeparator = index != 0,
                    )
                }
            }
        }
    }

    // ── Jellyfin 连接对话框（与首启账号中心 LanyinAccountHubPage 同款） ──
    if (showJellyfinDialog) {
        com.lladlam.melox.ui.provider.JellyfinConnectDialog(
            onDismiss = { showJellyfinDialog = false },
            onChanged = { revision++ },
        )
    }

    // ── 全屏登录覆盖层：Dialog 窗口承载，与本文件播放页 QQ 登录（第 1330 行附近）同款挂载 ──
    when (loginTarget) {
        MusicSource.QQMusic -> Dialog(
            onDismissRequest = { loginTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            QQMusicLoginScreen(
                onDismiss = { loginTarget = null },
                onLoggedIn = { loginTarget = null; revision++ },
            )
        }
        MusicSource.KugouLite -> Dialog(
            onDismissRequest = { loginTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            KugouLoginScreen(
                onDismiss = { loginTarget = null },
                onLoggedIn = { loginTarget = null; revision++ },
                lite = true,
            )
        }
        MusicSource.Bilibili -> Dialog(
            onDismissRequest = { loginTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            BilibiliLoginScreen(
                onDismiss = { loginTarget = null },
                onLoggedIn = { loginTarget = null; revision++ },
            )
        }
        MusicSource.Spotify -> Dialog(
            onDismissRequest = { loginTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            SpotifyLoginScreen(
                onDismiss = { loginTarget = null },
                onLoggedIn = { loginTarget = null; revision++ },
            )
        }
        MusicSource.YouTubeMusic -> Dialog(
            onDismissRequest = { loginTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            YouTubeLoginScreen(
                onDismiss = { loginTarget = null },
                onLoggedIn = { loginTarget = null; revision++ },
            )
        }
        MusicSource.Qishui -> Dialog(
            onDismissRequest = { loginTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            QishuiLoginScreen(
                onDismiss = { loginTarget = null },
                onLoggedIn = { loginTarget = null; revision++ },
            )
        }
        else -> Unit
    }
}

@Composable
private fun SettingsSetupBanner(
    session: NeteaseSessionStore,
    loginRevision: Int,
    onContinueSetup: () -> Unit,
) {
    val context = LocalContext.current
    // 「稍后设置」：本会话内隐藏，下次启动恢复。
    var dismissed by remember { mutableStateOf(false) }
    // 授权 / 登录大多发生在别的 Activity（系统授权框、独立登录页），回到本页时用 ON_RESUME 重查。
    var resumeRevision by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeRevision++ }
    val hasOnlineAccount = remember(resumeRevision, loginRevision, session.cookie) {
        val manager = ProviderAccountManager(context, neteaseSessionStore = session)
        MusicSource.entries.any { source ->
            when (source) {
                MusicSource.Local -> false
                MusicSource.AppleMusic -> com.lladlam.melox.core.provider.applemusic.AppleMusicSessionStore.read(context).hasUserAuthorization
                else -> manager.state(source).loggedIn
            }
        }
    }
    if (dismissed || hasOnlineAccount) return
    val accent = com.lladlam.melox.ui.theme.meloXAccent()
    SettingsGlassGroup {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MeloXSymbolIcon(
                symbol = MeloXSymbol.Info,
                modifier = Modifier.size(22.dp),
                color = accent,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("设置尚未完成", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    "登录任一在线音乐账号，即可使用对应的在线服务。",
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MeloXGlassButton(
                onClick = onContinueSetup,
                modifier = Modifier.weight(1f),
                style = MeloXGlassButtonStyle.BorderedProminent,
            ) { Text("继续完成设置") }
            MeloXGlassButton(
                onClick = { dismissed = true },
                modifier = Modifier.weight(1f),
                style = MeloXGlassButtonStyle.Plain,
            ) { Text("稍后设置") }
        }
    }
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun SettingsSectionCard(
    section: SettingsSection,
    onOpen: (SettingsRoute) -> Unit,
) {
    val accent = com.lladlam.melox.ui.theme.meloXAccent()
    MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
        section.items.forEach { item ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .meloXMorphOrigin(
                        key = "settings_item_${item.route.name}",
                        sourceCornerRadius = 14.dp,
                        pressScale = 0.985f,
                    )
                    .background(if (com.lladlam.melox.ui.glass.GlassAppearance.rendered.original)
                        MaterialTheme.colorScheme.surface else Color.Transparent),
            ) {
                MeloXIosListRow(
                    title = item.route.title,
                    leading = {
                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            MeloXActionIcon(item.symbol, Modifier.size(22.dp), accent)
                        }
                    },
                    chevronTint = accent,
                    onClick = { onOpen(item.route) },
                    showTopSeparator = item != section.items.first(),
                )
            }
        }
    }
}

@Composable
internal fun SettingsDetailScreen(route: SettingsRoute, source: MusicSource, session: NeteaseSessionStore, onBack: () -> Unit) {
    val context = LocalContext.current
    var subRoute by remember { mutableStateOf<SettingsRoute?>(null) }
    var retainedSubRoute by remember { mutableStateOf<SettingsRoute?>(null) }
    LaunchedEffect(subRoute) {
        if (subRoute != null) retainedSubRoute = subRoute
    }
    if (route == SettingsRoute.Developer) {
        AppLogsScreen(route.title, onBack)
        return
    }
    if (route == SettingsRoute.DailyHistory) {
        DailyHistoryRoute(title = route.title, onBack = onBack)
        return
    }
    val lanPlayer = if (route == SettingsRoute.Lan) {
        com.lladlam.melox.ui.player.LocalMeloXPlaybackState.current
            ?: com.lladlam.melox.ui.player.rememberMeloXPlaybackUiState(observeVolume = false)
    } else null
    val headsets = if (route == SettingsRoute.Playback) LocalHeadsets.current ?: rememberConnectedHeadsets() else null
    val motion = remember { ProductMotion() }
    var product by remember { mutableStateOf<android.bluetooth.BluetoothDevice?>(null) }
    Box(Modifier.fillMaxSize()) {
        if (route == SettingsRoute.About) {
            LunoraAboutPage(
                onBack = onBack,
                onOpenSettings = { target ->
                    retainedSubRoute = target
                    subRoute = target
                },
                header = { AboutBrand() },
                credits = { AboutCredits(context) },
            )
        } else MeloXPinnedListPage(
            title = route.title,
            onNavigateBack = onBack,
            edgeFeedback = false,
            bottomPadding = MeloXBottomContentClearance,
        ) {
            item(key = "settings-detail:${route.name}") {
                Column {
                    when (route) {
                        SettingsRoute.Lan -> lanPlayer?.let { LanSettings(context, it) }
                        SettingsRoute.Playback -> {
                            if (headsets != null) HeadsetButtons(headsets, motion, settings = true) { product = it.device }
                            PlaybackSettings(context)
                        }
                        SettingsRoute.PlayerAppearance -> PlayerAppearanceSettings(context)
                        SettingsRoute.Lyrics -> LyricsSettings(
                            context = context,
                            source = source,
                            onOpenSubRoute = { target ->
                                retainedSubRoute = target
                                subRoute = target
                            },
                        )
                        SettingsRoute.SystemPlayback -> SystemPlaybackSettings(context)
                        SettingsRoute.FloatingLyrics -> FloatingLyricsSettings(context)
                        SettingsRoute.Recognition -> MeloXRecognitionPanel(context)
                        SettingsRoute.Messages -> MessagesSettings(context)
                        SettingsRoute.ListenTogether -> ListenTogetherSettings(context)
                        SettingsRoute.KugouLiteVip -> if (source == MusicSource.KugouLite) KugouLiteVipSettings()
                        SettingsRoute.Content -> ContentSettings(context)
                        SettingsRoute.Storage -> StorageSettings(context)
                        SettingsRoute.TabLayout -> TabLayoutSettings(source) { target ->
                            retainedSubRoute = target
                            subRoute = target
                        }
                        SettingsRoute.TabHome -> TabHomeSettings(context)
                        SettingsRoute.TabMine -> TabMineSettings(context, source)
                        SettingsRoute.TabPlayer -> TabPlayerSettings(context)
                        SettingsRoute.TabBottom -> TabBottomSettings(context, source)
                        SettingsRoute.General -> {
                            var revision by remember { mutableStateOf(0) }
                            SettingsTransferRows { revision++ }
                            androidx.compose.runtime.key(revision) { GeneralSettings(context, source) }
                        }
                        SettingsRoute.RemoteConfig -> RemoteConfigSettings()
                        SettingsRoute.Plugins -> PluginSettings()
                        SettingsRoute.Legal -> LegalSettings(context)
                        SettingsRoute.Privacy -> PrivacySettings(context)
                        SettingsRoute.Experimental -> ExperimentalSettings(context, source, session)
                        else -> {}
                    }
                }
            }
        }
        if (headsets != null) {
            val current = headsets.devices.firstOrNull { it.device == product }
            LaunchedEffect(current?.device) { if (current == null) product = null }
            ProductOverlay(current, headsets, motion, com.lladlam.melox.ui.player.LocalMeloXPlaybackState.current,
                outputSheet = false) { product = null }
        }
        if (lanPlayer != null && com.lladlam.melox.ui.player.LocalMeloXPlaybackState.current == null) {
            com.lladlam.melox.ui.player.MeloXAudioOutputDialog(
                lanPlayer.showOutputPicker, { lanPlayer.showOutputPicker = false }, lanPlayer,
            )
        }
        val activeSub = subRoute ?: retainedSubRoute
        com.lladlam.melox.ui.MeloXInterruptiblePage(
            visible = subRoute != null,
            onBack = { subRoute = null },
            onExitFinished = { if (subRoute == null) retainedSubRoute = null },
            modifier = Modifier.fillMaxSize().zIndex(12f),
            originKey = activeSub?.let {
                if (route == SettingsRoute.About) guideOrigin(it) else "settings_sub_${it.name}"
            },
            originCornerRadius = 14.dp,
        ) {
            if (activeSub != null) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    SettingsDetailScreen(
                        route = activeSub,
                        source = source,
                        session = session,
                        onBack = { subRoute = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun LegalSettings(context: android.content.Context) {
    var selectedDocument by remember { mutableStateOf<MeloXLegalDocument?>(null) }
    var cloudControlEnabled by remember { mutableStateOf(MeloXRemoteConfigConsent.enabled(context)) }
    var showCloudControlConsent by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val consentVersion = remember {
        MeloXSettingsPreferences.string(context, "legal_consent_version")
    }

    SettingsGlassGroup {
        Column(Modifier.padding(16.dp)) {
            Text("Lunora 隐私与数据", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Text("本地曲库和播放偏好保存在设备上。登录或使用在线功能时，你选择的音乐平台会收到相关请求。", fontSize = 15.sp, lineHeight = 22.sp,
                modifier = Modifier.padding(top = 10.dp))
            Text("你可以在音乐服务中退出账户，在存储管理中清理缓存，在系统设置中撤回权限。应用日志仅在本机查看，导出位置由你选择。", fontSize = 14.sp, lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            Text(
                text = "当前文本版本：$MELOX_LEGAL_VERSION",
                modifier = Modifier.padding(top = 7.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Text(
                text = if (consentVersion.isBlank()) {
                    stringResource(R.string.settings_legal_no_consent)
                } else {
                    "已同意版本：$consentVersion"
                },
                modifier = Modifier.padding(top = 3.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .52f),
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
        MeloXIosListRow(
            title = stringResource(R.string.legal_privacy),
            leading = {
                MeloXSymbolIcon(
                    MeloXSymbol.Info,
                    Modifier.size(24.dp),
                    MeloXSystemColors.Blue,
                )
            },
            onClick = { selectedDocument = MeloXLegalDocument.PrivacyPolicy },
            showTopSeparator = false,
        )
        MeloXIosListRow(
            title = stringResource(R.string.settings_legal_disclaimer),
            leading = {
                MeloXSymbolIcon(
                    MeloXSymbol.Book,
                    Modifier.size(24.dp),
                    MeloXSystemColors.Blue,
                )
            },
            onClick = { selectedDocument = MeloXLegalDocument.Disclaimer },
            showTopSeparator = true,
        )
        MeloXIosListRow(
            title = stringResource(R.string.legal_cloud),
            leading = {
                MeloXSymbolIcon(
                    MeloXSymbol.Info,
                    Modifier.size(24.dp),
                    MeloXSystemColors.Blue,
                )
            },
            onClick = { selectedDocument = MeloXLegalDocument.CloudControlPrivacy },
            showTopSeparator = true,
        )
        MeloXIosListRow(
            title = stringResource(R.string.settings_legal_third_party),
            leading = {
                MeloXSymbolIcon(
                    MeloXSymbol.Book,
                    Modifier.size(24.dp),
                    MeloXSystemColors.Blue,
                )
            },
            onClick = { selectedDocument = MeloXLegalDocument.ThirdPartyMusicSources },
            showTopSeparator = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_legal_remote_toggle),
            value = cloudControlEnabled,
            note = stringResource(R.string.settings_legal_remote_note),
            grouped = true,
        ) { requested ->
            if (requested) {
                showCloudControlConsent = true
            } else {
                MeloXRemoteConfigConsent.reject(context)
                cloudControlEnabled = false
                scope.launch { MeloXRemoteConfigRuntime.clearCache(context) }
            }
        }
    }
    Text(
        stringResource(R.string.settings_legal_remote_footer),
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f),
    )

    selectedDocument?.let { document ->
        MeloXLegalDocumentDialog(
            document = document,
            onDismiss = { selectedDocument = null },
        )
    }
    if (showCloudControlConsent) {
        MeloXCloudControlConsentDialog(
            onReject = { showCloudControlConsent = false },
            onAccept = {
                MeloXRemoteConfigConsent.accept(context)
                MeloXRemoteConfigRuntime.initializeAndRefresh(context, BuildConfig.VERSION_CODE, force = true)
                cloudControlEnabled = true
                showCloudControlConsent = false
            },
        )
    }
}

@Composable
private fun PrivacySettings(context: android.content.Context) {
    var algorithmEnabled by remember { mutableStateOf(LocalRecommendationStore.isAlgorithmEnabled(context)) }
    var consent by remember { mutableStateOf(LocalRecommendationStore.hasPersonalizationConsent(context)) }
    var showPolicy by remember { mutableStateOf(false) }
    var showClearPersonalization by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableIntStateOf(10) }
    val progress by LocalRecommendationStore.progress

    LaunchedEffect(showPolicy) {
        if (!showPolicy) return@LaunchedEffect
        secondsLeft = 10
        while (secondsLeft > 0) { kotlinx.coroutines.delay(1_000L); secondsLeft-- }
    }

    SettingsGlassGroup {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.settings_privacy_data_title), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.settings_privacy_data_body), modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f), fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsExternalToggleRow(stringResource(R.string.settings_privacy_algorithm), algorithmEnabled, stringResource(R.string.settings_privacy_algorithm_note)) {
            algorithmEnabled = it
            LocalRecommendationStore.setAlgorithmEnabled(context, it)
            if (it && consent) LocalRecommendationEngine.start(context) else if (!it) LocalRecommendationEngine.stop()
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        Text(stringResource(R.string.settings_privacy_personalization), modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(if (consent) stringResource(R.string.settings_privacy_consented) else stringResource(R.string.settings_privacy_not_consented), modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .58f))
        SettingsActionButton(if (consent) stringResource(R.string.settings_privacy_withdraw) else stringResource(R.string.settings_privacy_read_policy)) {
            if (consent) {
                consent = false
                LocalRecommendationStore.clearPersonalization(context)
                LocalRecommendationEngine.stop()
            } else showPolicy = true
        }
        SettingsActionButton(stringResource(R.string.settings_privacy_clear_all)) { showClearPersonalization = true }
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.settings_privacy_status), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (progress.isFullAnalysis) "后台全量分析：${progress.stage} · ${progress.processed}/${progress.total}"
                else "快速更新：${progress.stage}",
                modifier = Modifier.padding(top = 8.dp),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
            )
            Text("模型后端：${progress.modelBackend}", modifier = Modifier.padding(top = 4.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .52f))
            progress.message?.let { Text(it, modifier = Modifier.padding(top = 5.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .52f)) }
        }
    }
    SettingsActionButton(stringResource(R.string.settings_privacy_start_full)) {
        if (algorithmEnabled && consent) LocalRecommendationEngine.startFullAnalysis(context)
    }
    if (showPolicy) {
        MeloXGlassDialog(visible = true, onDismiss = { if (secondsLeft == 0) showPolicy = false }) {
            Text(stringResource(R.string.settings_privacy_policy_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.settings_privacy_policy_body), modifier = Modifier.padding(top = 10.dp), fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(16.dp))
            SettingsActionButton(if (secondsLeft > 0) "请阅读后等待 ${secondsLeft} 秒" else stringResource(R.string.legal_agree_enable)) {
                if (secondsLeft == 0) {
                    consent = true; showPolicy = false
                    LocalRecommendationStore.setPersonalizationConsent(context, true)
                    LocalRecommendationStore.setConsentAt(context, System.currentTimeMillis())
                    if (algorithmEnabled) LocalRecommendationEngine.start(context)
                }
            }
        }
    }
    if (showClearPersonalization) {
        MeloXGlassDialog(visible = true, onDismiss = { showClearPersonalization = false }) {
            Text(stringResource(R.string.settings_privacy_clear_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.settings_privacy_clear_body), modifier = Modifier.padding(top = 10.dp), fontSize = 13.sp, lineHeight = 19.sp)
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) { showClearPersonalization = false }
                SettingsDangerButton(stringResource(R.string.settings_privacy_clear_confirm), Modifier.weight(1f)) {
                    LocalRecommendationEngine.stop()
                    LocalRecommendationStore.clearPersonalization(context)
                    consent = false
                    showClearPersonalization = false
                }
            }
        }
    }
}

@Composable
internal fun LyricsNotificationToggles(context: android.content.Context) {
    val lyricsChannel = MeloXPlaybackService.LYRICS_NOTIFICATION_CHANNEL
    val islandChannel = HyperOsFocusBridge.SUPER_ISLAND_CHANNEL
    var lyrics by remember { mutableStateOf(MeloXSettingsRuntime.lyricNotificationsEnabled) }
    var island by remember { mutableStateOf(MeloXSettingsPreferences.boolean(context, "hyperos_super_island_enabled", false)) }
    var revision by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { revision++ }
    val showIsland = HyperOsFocusBridge.isXiaomi()
    val supported = remember(revision) { showIsland && HyperOsFocusBridge.supportsSuperIsland(context) }
    var waitingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var blocked by remember { mutableStateOf<String?>(null) }

    // Re-evaluate channels on return from system settings. A blocked channel
    // keeps its preference so granting access later does not lose the choice.
    LaunchedEffect(revision, lyrics, island, supported) {
        val previous = blocked
        blocked = withContext(Dispatchers.IO) {
            when {
                (lyrics || previous == lyricsChannel) && !LyricNotificationAccess.canPost(context, lyricsChannel) -> lyricsChannel
                supported && (island || previous == islandChannel) &&
                    !LyricNotificationAccess.canPost(context, islandChannel) -> islandChannel
                else -> null
            }
        }
    }

    fun applyChannel(channel: String, enabled: Boolean) {
        if (channel == islandChannel) {
            island = enabled
            MeloXSettingsPreferences.setBoolean(context, "hyperos_super_island_enabled", enabled)
            if (!enabled) HyperOsFocusBridge.clearSuperIsland(context)
        } else {
            lyrics = enabled
            MeloXSettingsPreferences.setBoolean(context, "lyrics_notifications_enabled", enabled)
        }
        if (!enabled && blocked == channel) blocked = null
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requested = waitingFor
        waitingFor = null
        if (requested != null) {
            if (granted && (requested != islandChannel || supported)) applyChannel(requested, true)
            else blocked = requested
        }
    }

    fun change(channel: String, enabled: Boolean) {
        if (!enabled) {
            if (waitingFor == channel) waitingFor = null
            applyChannel(channel, false)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            if (waitingFor == null) {
                waitingFor = channel
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else if (LyricNotificationAccess.canPost(context, channel)) {
            applyChannel(channel, true)
        } else blocked = channel
    }

    SettingsExternalToggleRow(
        title = stringResource(R.string.settings_lyric_notification),
        value = lyrics,
        note = stringResource(R.string.settings_lyric_notification_note),
        grouped = true,
    ) { change(lyricsChannel, it) }

    if (supported) {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_hyperos_island),
            value = island,
            note = stringResource(R.string.settings_hyperos_island_note),
            grouped = true,
        ) { change(islandChannel, it) }
    } else if (showIsland) {
        MeloXIosListRow(
            title = stringResource(R.string.settings_hyperos_island),
            subtitle = stringResource(R.string.settings_island_unavailable),
            subtitleMaxLines = Int.MAX_VALUE,
        )
    }
    blocked?.let { channel ->
        MeloXIosListRow(
            title = stringResource(R.string.settings_lyrics_channels),
            subtitle = stringResource(R.string.settings_lyrics_blocked),
            subtitleMaxLines = Int.MAX_VALUE,
            onClick = { openLyricsNotificationSettings(context, channel) },
        )
    }
}

private fun openLyricsNotificationSettings(context: android.content.Context, channel: String) {
    val details = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    val manager = context.getSystemService(NotificationManager::class.java)
    val destination = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (manager.areNotificationsEnabled() && manager.getNotificationChannel(channel) != null) {
                Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_CHANNEL_ID, channel)
            } else Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
        } else null
    }.getOrNull()
    val launched = destination != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && runCatching {
        context.startActivity(destination.putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName))
    }.isSuccess
    if (!launched) runCatching { context.startActivity(details) }.onFailure {
        Toast.makeText(context, R.string.settings_lyrics_blocked, Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun SystemPlaybackSettings(context: android.content.Context) {
    var systemLyrics by remember { mutableStateOf(MeloXSettingsRuntime.systemLyricsEnabled) }

    SettingsGlassGroup {
        if (remember(context) { supportsXiaomiRearLyrics(context) }) {
            SettingsExternalToggleRow(
                title = stringResource(R.string.settings_xiaomi_rear_lyrics),
                value = booleanSetting(REAR_LYRICS_SETTING, true),
                note = stringResource(R.string.settings_xiaomi_rear_lyrics_note),
                grouped = true,
            ) { MeloXSettingsPreferences.setBoolean(context, REAR_LYRICS_SETTING, it) }
        }
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_system_lyrics),
            value = systemLyrics,
            note = stringResource(R.string.settings_system_lyrics_note),
            grouped = true,
        ) {
            systemLyrics = it
            MeloXSettingsPreferences.setBoolean(context, "system_lyrics_enabled", it)
        }
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_system_title_format),
            selected = MeloXSettingsRuntime.systemLyricTitleMode,
            items = listOf(
                MeloXSystemLyricTitleMode.LyricFirst to stringResource(R.string.settings_system_title_lyric),
                MeloXSystemLyricTitleMode.SongFirst to stringResource(R.string.settings_system_title_song),
            ),
            onSelected = { MeloXSettingsPreferences.setString(context, "system_lyrics_title_mode", it.name) },
            grouped = true,
        )
        LyricsNotificationToggles(context)
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        val notificationActions = listOf(
            com.lladlam.melox.playback.MeloXNotificationAction.PlayMode to stringResource(R.string.notification_mode_cycle),
            com.lladlam.melox.playback.MeloXNotificationAction.Favorite to stringResource(R.string.notification_action_favorite),
            com.lladlam.melox.playback.MeloXNotificationAction.FloatingLyrics to stringResource(R.string.notification_action_floating_lyrics),
            com.lladlam.melox.playback.MeloXNotificationAction.None to stringResource(R.string.settings_notification_none),
        )
        var leftAction by remember {
            mutableStateOf(
                com.lladlam.melox.playback.MeloXNotificationAction.fromPreference(
                    MeloXSettingsPreferences.string(context, "notification_left_action", "").takeIf { it.isNotBlank() },
                    com.lladlam.melox.playback.MeloXNotificationAction.PlayMode,
                ),
            )
        }
        var rightAction by remember {
            mutableStateOf(
                com.lladlam.melox.playback.MeloXNotificationAction.fromPreference(
                    MeloXSettingsPreferences.string(context, "notification_right_action", "").takeIf { it.isNotBlank() },
                    com.lladlam.melox.playback.MeloXNotificationAction.Favorite,
                ),
            )
        }
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_notification_left_action),
            selected = leftAction,
            items = notificationActions,
            onSelected = {
                leftAction = it
                MeloXSettingsPreferences.setString(context, "notification_left_action", it.name)
            },
            grouped = true,
        )
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_notification_right_action),
            selected = rightAction,
            items = notificationActions,
            onSelected = {
                rightAction = it
                MeloXSettingsPreferences.setString(context, "notification_right_action", it.name)
            },
            grouped = true,
        )
        Text(
            stringResource(R.string.settings_notification_slots_hint),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_notify_next_line), "lyrics_notification_next_line", false, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_notify_progress), "lyrics_notification_progress", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_notify_artwork), "lyrics_notification_artwork", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_notify_background_only), "lyrics_notification_background_only", false, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_notify_dismiss_paused), "lyrics_notification_dismiss_paused", true, grouped = true)
    }
    NotificationTemplateField(context, stringResource(R.string.settings_notify_title_template), "lyrics_notification_title_template", "{lyric}")
    NotificationTemplateField(context, stringResource(R.string.settings_notify_subtitle_template), "lyrics_notification_subtitle_template", "{song} · {artist}")
    NotificationTemplateField(context, stringResource(R.string.settings_notify_fallback), "lyrics_notification_fallback", "{song} · {artist}")
    Text(
        stringResource(R.string.settings_notify_variables),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .46f),
        fontSize = 11.sp,
        modifier = Modifier.padding(bottom = 10.dp),
    )
    SettingsActionButton(stringResource(R.string.settings_notify_test)) {
        val channel = MeloXPlaybackService.LYRICS_NOTIFICATION_CHANNEL
        if (!LyricNotificationAccess.canPost(context, channel)) {
            Toast.makeText(context, R.string.settings_lyrics_blocked, Toast.LENGTH_LONG).show()
            return@SettingsActionButton
        }
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(NotificationChannel(channel, context.getString(R.string.settings_notify_channel_lyrics), NotificationManager.IMPORTANCE_LOW))
            }
            manager.notify(
                10_043,
                NotificationCompat.Builder(context, channel)
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle("这是测试歌词")
                    .setContentText("Lunora · 通知模板预览")
                    .setStyle(NotificationCompat.BigTextStyle().bigText("这是测试歌词\n下一句歌词预览"))
                    .setSilent(true)
                    .build(),
            )
        }.onFailure {
            Toast.makeText(context, R.string.settings_lyrics_blocked, Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun LanSettings(context: android.content.Context, playback: com.lladlam.melox.ui.player.MeloXPlaybackUiState) {
    val showPicker = playback.showOutputPicker
    var enabled by remember { mutableStateOf(MeloXLanRuntime.isEnabled(context)) }
    var granted by remember { mutableStateOf(MeloXLanPermissions.has(context)) }
    var port by remember { mutableStateOf(MeloXLanRuntime.port(context)) }
    var address by remember { mutableStateOf<String?>(null) }
    var receiving by remember { mutableStateOf(MeloXLanRuntime.receiving()) }
    var name by remember { mutableStateOf(MeloXLanRuntime.deviceName(context)) }
    var nameText by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf(MeloXLanRuntime.pin(context)) }
    var reveal by remember { mutableStateOf(false) }
    var trusted by remember { mutableStateOf(MeloXLanRuntime.trustedDevices(context)) }
    var recent by remember { mutableStateOf(MeloXLanRuntime.recentPeers(context)) }
    var showPortDialog by remember { mutableStateOf(false) }
    var portText by remember { mutableStateOf(port.toString()) }
    var refresh by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        if (allowed) {
            enabled = true
            MeloXLanRuntime.setEnabled(context, true)
        }
        refresh++
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(reveal) {
        if (reveal) { kotlinx.coroutines.delay(30_000L); reveal = false }
    }
    LaunchedEffect(lifecycle, refresh, enabled, showPicker) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            reveal = false
            granted = MeloXLanPermissions.has(context)
            if (granted && enabled) MeloXLanRuntime.ensureStarted(context)
            while (isActive && !showPicker) {
                address = withContext(Dispatchers.IO) { com.lladlam.melox.lan.localIpv4Address() }
                receiving = MeloXLanRuntime.receiving()
                port = MeloXLanRuntime.port(context)
                if (receiving) {
                    val peers = MeloXLanRuntime.recentPeers(context)
                    if (recent.toString() != peers.toString()) recent = peers
                }
                kotlinx.coroutines.delay(4000)
            }
        }
    }
    val target = com.lladlam.melox.miplay.MiPlaySession.device?.name
        ?: com.lladlam.melox.dlna.DlnaSession.device?.name
        ?: com.lladlam.melox.lan.MeloXLanSession.device?.name
    SettingsGlassGroup {
        MeloXIosListRow(
            title = "搜索与投放",
            subtitle = target?.let { "已连接 · $it" } ?: "附近的 Lunora、小米妙播与 DLNA 设备",
            onClick = { reveal = false; playback.showOutputPicker = true },
        )
        MeloXIosListRow(
            title = "本机名称",
            subtitle = name,
            onClick = { nameText = name },
            showTopSeparator = true,
        )
    }
    Spacer(Modifier.height(12.dp))
    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = "允许附近设备连接本机",
            value = enabled && granted,
            note = "仅在可信网络中开启。关闭会结束本机接收与共享，仍可重新搜索附近设备。",
            grouped = true,
        ) { value ->
            reveal = false
            if (value && !MeloXLanPermissions.has(context)) {
                launcher.launch(MeloXLanPermissions.permission())
            } else {
                enabled = value
                MeloXLanRuntime.setEnabled(context, value)
                refresh++
            }
        }
        MeloXIosListRow(
            title = when {
                !granted -> "需要局域网权限"
                !enabled -> "接收已关闭"
                address == null -> "未检测到局域网地址"
                receiving -> "可接收 · $address"
                !MeloXLanRuntime.isAvailable() -> "等待播放服务就绪"
                else -> "接收未启动，请检查端口"
            },
            subtitle = if (!granted) "点击查看应用权限" else "点击刷新网络与接收状态",
            onClick = {
                if (!granted) context.startActivity(android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", context.packageName, null)))
                else refresh++
            },
            showTopSeparator = true,
        )
        MeloXIosListRow(
            title = "控制端口",
            subtitle = port.toString(),
            onClick = {
                portText = port.toString()
                showPortDialog = true
            },
            showTopSeparator = true,
        )
        if (enabled && granted && receiving) {
            MeloXIosListRow(
                title = "配对码",
                subtitle = if (reveal) pin else "点击查看四位配对码",
                onClick = { reveal = !reveal },
                trailing = {
                    Text("换一个", color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            pin = MeloXLanRuntime.regeneratePin(context)
                            reveal = true
                        }.padding(vertical = 14.dp))
                },
                showTopSeparator = true,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    SettingsGlassGroup {
        if (trusted.isEmpty()) {
            MeloXIosListRow(
                title = "常用设备",
                subtitle = "还没有添加设备",
                showTopSeparator = true,
            )
        } else {
            trusted.forEach { device ->
                val id = device.optString("deviceId")
                val name = device.optString("name").ifBlank { device.optString("platform") }
                MeloXIosListRow(
                    title = name.ifBlank { "常用设备" },
                    subtitle = device.optString("platform"),
                    trailing = {
                        Text(
                            "移除",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                MeloXLanRuntime.removeTrusted(context, id)
                                trusted = MeloXLanRuntime.trustedDevices(context)
                            },
                        )
                    },
                    showTopSeparator = true,
                )
            }
        }
        val recentToAdd = recent.filter { peer ->
            trusted.none { it.optString("deviceId") == peer.optString("deviceId") }
        }
        if (recentToAdd.isNotEmpty()) {
            MeloXIosListRow(
                title = "最近连接",
                subtitle = null,
                showTopSeparator = true,
            )
            recentToAdd.forEach { peer ->
                val id = peer.optString("deviceId")
                val name = peer.optString("name").ifBlank { peer.optString("platform") }
                val platform = peer.optString("platform")
                MeloXIosListRow(
                    title = name.ifBlank { "最近连接" },
                    subtitle = platform,
                    trailing = {
                        Text(
                            "添加",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                MeloXLanRuntime.trustPeer(context, id, name, platform)
                                trusted = MeloXLanRuntime.trustedDevices(context)
                                recent = MeloXLanRuntime.recentPeers(context)
                            },
                        )
                    },
                    showTopSeparator = true,
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SettingsInfoCard("在同一 Wi-Fi 下打开另一台设备的接收开关，选择「搜索与投放」并输入对方配对码。找不到 Lunora 时可按对方的局域网 IP 查找。常用设备重新连接时仍需验证。")
    nameText?.let { draft ->
        MeloXGlassDialog(visible = true, onDismiss = { nameText = null }) {
            Text("本机名称", style = MaterialTheme.typography.titleLarge)
            MeloXGlassTextField(value = draft, onValueChange = { text ->
                nameText = text.filterNot { it.isISOControl() }.take(32)
            }, placeholder = { Text("输入设备名称") })
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton("取消", Modifier.weight(1f)) { nameText = null }
                SettingsActionButton("保存", Modifier.weight(1f)) {
                    if (draft.isNotBlank()) {
                        MeloXLanRuntime.rename(context, draft)
                        name = MeloXLanRuntime.deviceName(context)
                        nameText = null
                    }
                }
            }
        }
    }
    if (showPortDialog) {
        MeloXGlassDialog(visible = true, onDismiss = { showPortDialog = false }) {
            Text("控制端口", style = MaterialTheme.typography.titleLarge)
            Text(
                "请输入 1024 到 65535 之间的端口。被占用时会尝试后续 9 个端口，页面显示实际监听端口。",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .56f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            MeloXGlassTextField(
                value = portText,
                onValueChange = { value -> portText = value.filter(Char::isDigit).take(5) },
                placeholder = { Text("47831") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) {
                    showPortDialog = false
                }
                SettingsActionButton(stringResource(R.string.action_done), Modifier.weight(1f)) {
                    val requested = portText.toIntOrNull()
                    if (requested != null && requested in 1024..65535) {
                        if (requested != port) port = MeloXLanRuntime.setPort(context, requested)
                        refresh++
                        showPortDialog = false
                        if (port != requested) Toast.makeText(context, "端口被占用，已使用 $port", Toast.LENGTH_LONG).show()
                    } else Toast.makeText(context, "请输入 1024 到 65535 之间的端口", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
private fun ExperimentalSettings(context: android.content.Context, source: MusicSource, session: NeteaseSessionStore) {
    var cliEnabled by remember { mutableStateOf(MeloXSettingsPreferences.boolean(context, "experimental_cli_enabled", false)) }
    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_cli_title),
            value = cliEnabled,
            note = stringResource(R.string.settings_cli_note),
            grouped = true,
        ) { enabled ->
            cliEnabled = enabled
            MeloXSettingsPreferences.setBoolean(context, "experimental_cli_enabled", enabled)
        }
    }
    if (cliEnabled) {
        SettingsInfoCard(stringResource(R.string.settings_cli_usage))
    }
    Spacer(Modifier.height(10.dp))
    var mcpEnabled by remember { mutableStateOf(com.lladlam.melox.platform.mcp.MeloXMcpRuntime.isEnabled(context)) }
    var mcpError by remember { mutableStateOf<String?>(null) }
    var mcpCopied by remember { mutableStateOf(false) }
    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_mcp_title),
            value = mcpEnabled,
            note = stringResource(R.string.settings_mcp_note),
            grouped = true,
        ) { enabled ->
            mcpEnabled = enabled
            mcpCopied = false
            mcpError = com.lladlam.melox.platform.mcp.MeloXMcpRuntime.setEnabled(context, enabled)
        }
    }
    if (mcpEnabled) {
        val endpoint = com.lladlam.melox.platform.mcp.MeloXMcpRuntime.endpoint(context)
        val token = com.lladlam.melox.platform.mcp.MeloXMcpRuntime.token(context)
        SettingsInfoCard(
            stringResource(R.string.settings_mcp_endpoint, endpoint) + "\n" +
                stringResource(R.string.settings_mcp_token, token),
        )
        SettingsActionButton(stringResource(R.string.settings_mcp_copy_token)) {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard?.setPrimaryClip(
                android.content.ClipData.newPlainText("Lunora MCP token", token),
            )
            mcpCopied = true
        }
        if (mcpCopied) {
            Text(
                stringResource(R.string.settings_mcp_copied),
                color = MeloXSystemColors.Red,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            )
        }
        mcpError?.let { SettingsInfoCard(stringResource(R.string.settings_mcp_failed, it)) }
    }
    Spacer(Modifier.height(10.dp))
    var playbackEnabled by remember { mutableStateOf(PlaybackAccountStore.isEnabled(context)) }
    var showQQLogin by remember { mutableStateOf(false) }
    var showClearPlaybackConfirmation by remember { mutableStateOf(false) }
    var showClearLyricBindingsConfirmation by remember { mutableStateOf(false) }
    var showClearBilibiliAssociationsConfirmation by remember { mutableStateOf(false) }
    var bilibiliLyricAlignment by remember(source) {
        mutableStateOf(MeloXSettingsPreferences.boolean(context, "bilibili_lyric_audio_alignment", false))
    }
    var bilibiliDirectedTraffic by remember(source) {
        mutableStateOf(
            com.lladlam.melox.core.provider.bilibili.BilibiliDirectedTrafficPolicy.isEnabled(context),
        )
    }
    var refreshRevision by remember { mutableIntStateOf(0) }
    var autoSyncEnabled by remember(source) {
        mutableStateOf(MeloXSettingsRuntime.autoSyncWordLyricsEnabled)
    }
    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = hotStringResource(R.string.settings_autosync_word),
            value = autoSyncEnabled,
            note = hotStringResource(R.string.settings_autosync_word_note),
            grouped = true,
        ) { enabled ->
            autoSyncEnabled = enabled
            MeloXSettingsPreferences.setBoolean(context, "autosync_word_lyrics_enabled", enabled)
        }
    }
    Spacer(Modifier.height(10.dp))
    if (autoSyncEnabled) {
        SettingsGlassGroup { AutoSyncModelPanel(context) }
        Spacer(Modifier.height(10.dp))
    }

    val neteaseLoginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) refreshRevision++
    }

    if (source == MusicSource.Bilibili) {
        SettingsInfoCard("登录 B 站后可在播放音质中选择 Hi-Res。仅在当前账号有权限且作品提供高解析音轨时使用，否则自动选择可用音质。")
        SettingsGlassGroup {
            SettingsExternalToggleRow(
                title = stringResource(R.string.settings_bilibili_align),
                value = bilibiliLyricAlignment,
                grouped = true,
            ) { enabled ->
                bilibiliLyricAlignment = enabled
                MeloXSettingsPreferences.setBoolean(context, "bilibili_lyric_audio_alignment", enabled)
            }
        }
        SettingsInfoCard(stringResource(R.string.settings_bilibili_align_warning))
        Spacer(Modifier.height(10.dp))
        SettingsGlassGroup {
            SettingsExternalToggleRow(
                title = stringResource(R.string.settings_bilibili_directed_traffic),
                value = bilibiliDirectedTraffic,
                note = stringResource(R.string.settings_bilibili_directed_traffic_note),
                grouped = true,
            ) { enabled ->
                bilibiliDirectedTraffic = enabled
                com.lladlam.melox.core.provider.bilibili.BilibiliDirectedTrafficPolicy
                    .setEnabled(context, enabled)
            }
        }
        SettingsInfoCard(stringResource(R.string.settings_bilibili_directed_traffic_warning))
        Spacer(Modifier.height(10.dp))
        SettingsActionButton(stringResource(R.string.settings_bilibili_clear)) { showClearBilibiliAssociationsConfirmation = true }
        Spacer(Modifier.height(10.dp))
    }

    if (showClearBilibiliAssociationsConfirmation) {
        MeloXGlassDialog(visible = true, onDismiss = { showClearBilibiliAssociationsConfirmation = false }) {
            Text(stringResource(R.string.settings_bilibili_clear_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.settings_bilibili_clear_body), Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) { showClearBilibiliAssociationsConfirmation = false }
                SettingsActionButton(stringResource(R.string.provider_clear), Modifier.weight(1f)) {
                    BilibiliPlaybackAssociationStore.clear(context)
                    showClearBilibiliAssociationsConfirmation = false
                }
            }
        }
    }

    if (showQQLogin) {
        Dialog(
            onDismissRequest = { showQQLogin = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            QQMusicLoginScreen(
                onDismiss = { showQQLogin = false },
                onLoggedIn = { showQQLogin = false; refreshRevision++ },
                targetSlot = PlaybackAccountSlot.Playback,
            )
        }
    }

    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_playback_second_account),
            value = playbackEnabled,
            grouped = true,
        ) { enabled ->
            playbackEnabled = enabled
            PlaybackAccountStore.setEnabled(context, enabled)
            if (!enabled) ProviderPlaybackQualityRuntime.clear()
        }
    }
    if (playbackEnabled) {
        Spacer(Modifier.height(10.dp))
        SettingsGlassGroup {
            SettingsInfoCard(stringResource(R.string.settings_playback_second_account_note))
        }
        Spacer(Modifier.height(10.dp))

        val neteaseCookie = remember(refreshRevision) { NeteaseSessionStore.readPlaybackCookie(context) }
        val qqLoggedIn = remember(refreshRevision) { QQMusicSessionStore.read(context, playback = true).isLoggedIn }

        SettingsGlassGroup {
            MeloXIosListRow(
                title = stringResource(R.string.account_netease),
                subtitle = if (NeteaseSessionStore.containsMusicU(neteaseCookie)) stringResource(R.string.provider_logged_in) else stringResource(R.string.provider_not_signed_in),
                leading = { MeloXSymbolIcon(MeloXSymbol.MusicNote, Modifier.size(24.dp), MaterialTheme.colorScheme.primary) },
                onClick = { neteaseLoginLauncher.launch(MeloXNeteaseLoginActivity.createIntent(context, PlaybackAccountSlot.Playback)) },
                showTopSeparator = false,
            )
            MeloXIosListRow(
                title = stringResource(R.string.settings_qq_music),
                subtitle = if (qqLoggedIn) stringResource(R.string.provider_logged_in) else stringResource(R.string.provider_not_signed_in),
                leading = { MeloXSymbolIcon(MeloXSymbol.MusicNote, Modifier.size(24.dp), MaterialTheme.colorScheme.primary) },
                onClick = { showQQLogin = true },
            )
            MeloXIosListRow(
                title = stringResource(R.string.settings_apple_music),
                leading = { MeloXSymbolIcon(MeloXSymbol.MusicNote, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)) },
                onClick = null,
            )
        }
        Spacer(Modifier.height(10.dp))
        SettingsDangerButton(stringResource(R.string.settings_clear_second_accounts)) { showClearPlaybackConfirmation = true }
        MeloXGlassDialog(
            visible = showClearPlaybackConfirmation,
            onDismiss = { showClearPlaybackConfirmation = false },
        ) {
            Text(stringResource(R.string.settings_clear_second_accounts_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.settings_clear_second_accounts_body),
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) { showClearPlaybackConfirmation = false }
                SettingsActionButton(stringResource(R.string.provider_clear), Modifier.weight(1f)) {
                    PlaybackAccountStore.clear(context)
                    ProviderPlaybackQualityRuntime.clear()
                    refreshRevision++
                    showClearPlaybackConfirmation = false
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    if (!MeloXSettingsRuntime.automaticLyricSelectionEnabled) {
        SettingsInfoCard(stringResource(R.string.settings_auto_lyrics_required))
        return
    }
    var enabled by remember {
        mutableStateOf(MeloXSettingsPreferences.boolean(context, "experimental_lyric_strong_binding", false))
    }
    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_lyric_binding),
            value = enabled,
            grouped = true,
        ) { value ->
            enabled = value
            MeloXSettingsPreferences.setBoolean(context, "experimental_lyric_strong_binding", value)
            if (!value) com.lladlam.melox.core.lyrics.LyricBindingStore.clear(context)
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsDangerButton(stringResource(R.string.settings_clear_lyric_bindings)) {
        showClearLyricBindingsConfirmation = true
    }
    MeloXGlassDialog(
        visible = showClearLyricBindingsConfirmation,
        onDismiss = { showClearLyricBindingsConfirmation = false },
    ) {
        Text(stringResource(R.string.settings_clear_lyric_bindings_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.settings_clear_lyric_bindings_body),
            modifier = Modifier.padding(top = 8.dp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) {
                showClearLyricBindingsConfirmation = false
            }
            SettingsDangerButton(stringResource(R.string.provider_clear), Modifier.weight(1f)) {
                com.lladlam.melox.core.lyrics.LyricBindingStore.clear(context)
                showClearLyricBindingsConfirmation = false
            }
        }
    }
}

@Composable
private fun NotificationTemplateField(
    context: android.content.Context,
    title: String,
    key: String,
    default: String,
) {
    var value by remember(key) { mutableStateOf(MeloXSettingsPreferences.string(context, key, default)) }
    Text(title, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f), modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
    MeloXGlassTextField(
        value = value,
        onValueChange = {
            value = it.take(80)
            MeloXSettingsPreferences.setString(context, key, value)
        },
        modifier = Modifier.fillMaxWidth(),
        textStyle = androidx.compose.ui.text.TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
    )
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun FloatingLyricsSettings(context: android.content.Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        Text(
            text = stringResource(R.string.settings_floating_requires_android_8),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
        )
        return
    }
    val enabled = MeloXSettingsRuntime.floatingLyricsEnabled

    fun unavailable() {
        Toast.makeText(context, R.string.settings_floating_unavailable, Toast.LENGTH_SHORT).show()
    }

    fun startFloatingLyrics() {
        if (!AndroidSettings.canDrawOverlays(context)) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, MeloXFloatingLyricsService::class.java))
            MeloXSettingsPreferences.setBoolean(context, "floating_lyrics_enabled", true)
        } catch (_: RuntimeException) {
            unavailable()
        }
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        startFloatingLyrics()
    }

    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_floating_show),
            value = enabled,
            note = stringResource(R.string.settings_floating_show_note),
            grouped = true,
        ) { shouldEnable ->
            if (!shouldEnable) {
                MeloXSettingsPreferences.setBoolean(context, "floating_lyrics_enabled", false)
                context.stopService(Intent(context, MeloXFloatingLyricsService::class.java))
            } else if (AndroidSettings.canDrawOverlays(context)) {
                startFloatingLyrics()
            } else {
                try {
                    overlayPermissionLauncher.launch(
                        Intent(
                            AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                } catch (_: RuntimeException) {
                    unavailable()
                }
            }
        }
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_floating_secondary),
            selected = MeloXSettingsRuntime.floatingSecondaryMode,
            items = listOf(
                MeloXSecondaryLyricMode.Auto to stringResource(R.string.settings_floating_secondary_auto),
                MeloXSecondaryLyricMode.Translation to stringResource(R.string.settings_floating_translation),
                MeloXSecondaryLyricMode.Romanization to stringResource(R.string.settings_floating_romanization),
                MeloXSecondaryLyricMode.NextLine to stringResource(R.string.settings_floating_next_line),
                MeloXSecondaryLyricMode.Hidden to stringResource(R.string.settings_floating_hidden),
            ),
            onSelected = { MeloXSettingsPreferences.setString(context, "floating_lyrics_secondary_mode", it.name) },
            grouped = true,
        )
        LyricsChoiceSetting(
            context,
            stringResource(R.string.settings_floating_font_size),
            "floating_lyrics_font_size",
            18,
            listOf(14, 16, 18, 20, 24, 28),
            grouped = true,
        ) { "$it sp" }
        SettingsToggleRow(context, stringResource(R.string.settings_floating_contrast), "floating_lyrics_high_contrast", true, stringResource(R.string.settings_floating_contrast_note), grouped = true)
    }
}

@Composable
private fun PlaybackSettings(context: android.content.Context) {
    var quality by remember { mutableStateOf(MusicQualityPreferences.read(context)) }
    var volumeMode by remember { mutableStateOf(MeloXSettingsRuntime.volumeControlMode) }
    AudioOutputSettings()
    Spacer(Modifier.height(18.dp))
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_playback_quality),
            selected = quality,
            items = MusicQuality.entries.map { it to it.title },
            onSelected = { quality = it; PlaybackCommands.changeQuality(context, it) },
            grouped = true,
        )
        var networkQualityEnabled by remember {
            mutableStateOf(com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.isEnabled(context))
        }
        var wifiQuality by remember {
            mutableStateOf(com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.wifiQuality(context))
        }
        var mobileQuality by remember {
            mutableStateOf(com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.mobileQuality(context))
        }
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_network_quality_auto),
            value = networkQualityEnabled,
            note = stringResource(R.string.settings_network_quality_auto_note),
            grouped = true,
        ) { enabled ->
            networkQualityEnabled = enabled
            com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.setEnabled(context, enabled)
            com.lladlam.melox.playback.MeloXNetworkQualityMonitor.refresh(context)
        }
        if (networkQualityEnabled) {
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_network_quality_wifi),
                selected = wifiQuality,
                items = MusicQuality.entries.map { it to it.title },
                onSelected = {
                    wifiQuality = it
                    com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.setWifiQuality(context, it)
                    com.lladlam.melox.playback.MeloXNetworkQualityMonitor.refresh(context)
                },
                grouped = true,
            )
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_network_quality_mobile),
                selected = mobileQuality,
                items = MusicQuality.entries.map { it to it.title },
                onSelected = {
                    mobileQuality = it
                    com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.setMobileQuality(context, it)
                    com.lladlam.melox.playback.MeloXNetworkQualityMonitor.refresh(context)
                },
                grouped = true,
            )
        }
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_volume_slider),
            selected = volumeMode,
            items = listOf(
                MeloXVolumeControlMode.System to stringResource(R.string.settings_volume_system),
                MeloXVolumeControlMode.Player to stringResource(R.string.settings_volume_player),
            ),
            onSelected = { volumeMode = it; MeloXSettingsPreferences.setString(context, "playback_volume_mode", it.name) },
            grouped = true,
        )
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_show_volume_slider),
            "playback_show_volume_slider",
            true,
            stringResource(R.string.settings_show_volume_slider_note),
            grouped = true,
        )
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_allow_other_apps),
            "playback_allow_other_apps",
            false,
            stringResource(R.string.settings_allow_other_apps_note),
            grouped = true,
        )
        SettingsToggleRow(context, stringResource(R.string.settings_remember_player_page), "playback_remember_page", true, grouped = true)
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_save_queue_on_exit),
            "playback_save_queue",
            true,
            stringResource(R.string.settings_save_queue_on_exit_note),
            grouped = true,
        )
        SettingsToggleRow(context, stringResource(R.string.settings_background_after_task), "playback_background_after_task", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_heart_mode_on_launch), "playback_heart_mode_on_launch", false, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_previous_restarts), "playback_previous_restarts", true, grouped = true)
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_cloud_shuffle),
            "playback_cloud_shuffle",
            true,
            stringResource(R.string.settings_cloud_shuffle_note),
            grouped = true,
        )
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_skip_unavailable),
            "playback_skip_unavailable",
            true,
            stringResource(R.string.settings_skip_unavailable_note),
            grouped = true,
        )
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_show_quality_tip),
            "player_show_quality_tip",
            true,
            stringResource(R.string.settings_show_quality_tip_note),
            grouped = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    EqualizerSettings(context)
    Spacer(Modifier.height(10.dp))
    AutoMixSettings(context)
    Spacer(Modifier.height(10.dp))
    AnalysisCacheSettings(context)
}

@Composable
internal fun EqualizerSettings(context: android.content.Context) {
    var enabled by remember { mutableStateOf(MeloXSettingsPreferences.boolean(context, "equalizer_enabled", false)) }
    var preset by remember { mutableStateOf(MeloXSettingsPreferences.string(context, "equalizer_preset", "Flat")) }
    var preamp by remember { mutableStateOf(MeloXSettingsPreferences.number(context, "equalizer_preamp_db", 0f)) }
    SettingsExternalToggleRow(stringResource(R.string.settings_equalizer), enabled, stringResource(R.string.settings_equalizer_note)) {
        enabled = it
        MeloXSettingsPreferences.setBoolean(context, "equalizer_enabled", it)
    }
    if (!enabled) return
    Text(stringResource(R.string.settings_eq_presets), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
    Spacer(Modifier.height(8.dp))
    SettingsGlassGroup {
        MeloXEqualizerController.PRESETS.keys.forEach { value ->
            val label = mapOf(
                "Flat" to stringResource(R.string.settings_eq_flat), "Bass" to stringResource(R.string.settings_eq_bass), "Vocal" to stringResource(R.string.settings_eq_vocal), "Treble" to stringResource(R.string.settings_eq_treble),
                "Electronic" to "电子", "Rock" to "摇滚", "Classical" to "古典", "Custom" to stringResource(R.string.settings_eq_custom),
            ).getValue(value)
            SettingsChoiceRow(label, preset == value) {
                preset = value
                MeloXSettingsPreferences.setString(context, "equalizer_preset", value)
            }
        }
    }
    if (preset == "Custom") {
        Spacer(Modifier.height(12.dp))
        listOf("31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz", "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz")
            .forEachIndexed { index, label ->
                var gain by remember(index) {
                    mutableStateOf(MeloXSettingsPreferences.number(context, "equalizer_custom_band_$index", 0f))
                }
                SettingsFloatSlider(label, gain, -12f..12f, 47, { value ->
                    val rounded = kotlin.math.round(value * 2f) / 2f
                    if (rounded > 0f) "+%.1f dB".format(rounded) else "%.1f dB".format(rounded)
                }) { value ->
                    gain = kotlin.math.round(value * 2f) / 2f
                    MeloXSettingsPreferences.setFloat(context, "equalizer_custom_band_$index", gain)
                }
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.settings_eq_preamp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
    Spacer(Modifier.height(8.dp))
    SettingsFloatSlider(stringResource(R.string.settings_eq_input_gain), preamp, -12f..12f, 47, { value ->
        val rounded = kotlin.math.round(value * 2f) / 2f
        if (rounded > 0f) "+%.1f dB".format(rounded) else "%.1f dB".format(rounded)
    }) { value ->
        preamp = kotlin.math.round(value * 2f) / 2f
        MeloXSettingsPreferences.setFloat(context, "equalizer_preamp_db", preamp)
    }
}

@Composable
private fun AutoMixSettings(context: android.content.Context) {
    var settings by remember { mutableStateOf(MeloXAutoMixSettings.read(context)) }
    fun refresh() { settings = MeloXAutoMixSettings.read(context) }
    var showSmartQueueIntro by remember { mutableStateOf(false) }

    val legacyAutoMix = remember { MeloXSettingsPreferences.boolean(context, "playback_auto_mix", false) }
    val autoMixEnabled = com.lladlam.melox.playback.MeloXPlaybackModeRuntime.autoMixEnabled
    LaunchedEffect(legacyAutoMix) {
        if (legacyAutoMix) {
            MeloXPlaybackModePreferences.setAutoMix(context, true)
            MeloXSettingsPreferences.setBoolean(context, "playback_auto_mix", false)
        }
    }
    SettingsGlassGroup {
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_automix),
            value = autoMixEnabled,
            note = stringResource(R.string.settings_automix_note),
            grouped = true,
        ) {
            MeloXPlaybackModePreferences.setAutoMix(context, it)
        }
        if (autoMixEnabled) {
            SettingsExternalToggleRow(
                title = stringResource(R.string.settings_automix_loop),
                value = settings.mixLoops,
                note = stringResource(R.string.settings_automix_loop_note),
                grouped = true,
            ) {
                MeloXPlaybackModePreferences.setAutoMixBoolean(context, "automix_loop", it)
                refresh()
            }
        }
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_transition_animation),
            value = MeloXSettingsRuntime.transitionUiEnabled,
            grouped = true,
        ) { enabled ->
            MeloXSettingsPreferences.setBoolean(context, "transition_ui_enabled", enabled)
            MeloXSettingsRuntime.transitionUiEnabled = enabled
        }
    }
    if (autoMixEnabled) {
        Spacer(Modifier.height(10.dp))
        if (settings.mode == MeloXAutoMixMode.Smart) SettingsGlassGroup {
            SettingsExternalToggleRow(
                title = stringResource(R.string.settings_smart_queue),
                value = MeloXSettingsRuntime.smartQueueEnabled,
                grouped = true,
            ) { enabled ->
                if (enabled && !MeloXSettingsPreferences.boolean(context, "smart_queue_intro_shown", false)) {
                    showSmartQueueIntro = true
                } else {
                    MeloXPlaybackModePreferences.setSmartQueue(context, enabled)
                    MeloXSettingsRuntime.smartQueueEnabled = enabled
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        SettingsGlassGroup {
            MeloXSettingsDropdown(
            title = stringResource(R.string.settings_automix_mode),
            selected = settings.mode,
            items = listOf(MeloXAutoMixMode.Smart to stringResource(R.string.settings_automix_smart), MeloXAutoMixMode.Fixed to stringResource(R.string.settings_automix_fixed)),
            onSelected = { MeloXPlaybackModePreferences.setAutoMixString(context, "automix_mode", it.name); refresh() },
            grouped = true,
        )
        if (settings.mode == MeloXAutoMixMode.Smart) {
            SettingsExternalToggleRow(stringResource(R.string.settings_skip_quiet_opening), settings.skipQuietOpening, stringResource(R.string.settings_skip_quiet_opening_note), grouped = true) {
                MeloXPlaybackModePreferences.setAutoMixBoolean(context, "automix_skip_quiet_opening", it)
                refresh()
            }
            val limitOptions = listOf(
                -1 to "不限",
                20 to "前 20 首",
                40 to "前 40 首",
                60 to "前 60 首",
                100 to "前 100 首",
            )
            MeloXSettingsDropdown(
                title = "队列分析上限",
                selected = limitOptions.minByOrNull {
                    kotlin.math.abs(settings.smartQueueAnalysisLimit - it.first)
                }?.first ?: 60,
                items = limitOptions,
                onSelected = { MeloXPlaybackModePreferences.setAutoMixInt(context, "automix_smart_queue_analysis_limit", it); refresh() },
                grouped = true,
            )
            SettingsExternalToggleRow(stringResource(R.string.settings_analyze_streaming), settings.analyzeStreaming, stringResource(R.string.settings_analyze_streaming_note), grouped = true) {
                MeloXPlaybackModePreferences.setAutoMixBoolean(context, "automix_analyze_streaming", it)
                refresh()
            }
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_smart_transition_length),
                selected = settings.transitionBars,
                items = listOf(4, 8, 16).map { it to "$it 小节" },
                onSelected = { MeloXPlaybackModePreferences.setAutoMixInt(context, "automix_transition_bars", it); refresh() },
                grouped = true,
            )
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_tail_cut),
                selected = settings.tailCutBars,
                items = listOf(0 to stringResource(R.string.settings_tail_keep), 2 to "提前 2 小节", 4 to "提前 4 小节", 8 to "提前 8 小节"),
                onSelected = { MeloXPlaybackModePreferences.setAutoMixInt(context, "automix_tail_cut_bars", it); refresh() },
                grouped = true,
            )
            val confidenceOptions = listOf(.30f, .42f, .55f, .70f)
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_min_confidence),
                selected = confidenceOptions.minByOrNull { kotlin.math.abs(settings.minimumConfidence - it) } ?: .42f,
                items = confidenceOptions.map { it to "${(it * 100).roundToInt()}%" },
                onSelected = { MeloXPlaybackModePreferences.setAutoMixFloat(context, "automix_minimum_confidence", it); refresh() },
                grouped = true,
            )
        }
        val durationOptions = listOf(3_000L, 6_000L, 8_000L, 12_000L, 16_000L, 20_000L)
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_crossfade_duration),
            selected = durationOptions.minByOrNull { kotlin.math.abs(settings.fixedDurationMs - it) } ?: 6_000L,
            items = durationOptions.map { it to "${it / 1_000} 秒" },
            onSelected = { MeloXPlaybackModePreferences.setAutoMixLong(context, "automix_fixed_duration_ms", it); refresh() },
            grouped = true,
        )
        val preloadOptions = listOf(30_000L, 60_000L, 90_000L, 120_000L, 180_000L)
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_preload_lead),
            selected = preloadOptions.minByOrNull { kotlin.math.abs(settings.preloadLeadMs - it) } ?: 60_000L,
            items = preloadOptions.map { it to "${it / 1_000} 秒" },
            onSelected = { MeloXPlaybackModePreferences.setAutoMixLong(context, "automix_preload_lead_ms", it); refresh() },
            grouped = true,
        )
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_fade_curve),
            selected = settings.fadeCurve,
            items = listOf(
                MeloXAutoMixFadeCurve.EqualPower to stringResource(R.string.settings_fade_equal_power),
                MeloXAutoMixFadeCurve.Smooth to stringResource(R.string.settings_fade_smooth),
                MeloXAutoMixFadeCurve.Linear to stringResource(R.string.settings_fade_linear),
            ),
            onSelected = { MeloXPlaybackModePreferences.setAutoMixString(context, "automix_fade_curve", it.name); refresh() },
            grouped = true,
        )
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_analysis_fallback),
            selected = settings.fallback,
            items = listOf(
                MeloXAutoMixFallback.Crossfade to stringResource(R.string.settings_fallback_selected_duration),
                MeloXAutoMixFallback.ShortCrossfade to stringResource(R.string.settings_fallback_short_crossfade),
                MeloXAutoMixFallback.Normal to stringResource(R.string.settings_fallback_normal),
            ),
            onSelected = { MeloXPlaybackModePreferences.setAutoMixString(context, "automix_fallback", it.name); refresh() },
            grouped = true,
        )
        SettingsExternalToggleRow(stringResource(R.string.settings_tempo_matching), settings.tempoMatching, stringResource(R.string.settings_tempo_matching_note), grouped = true) {
            MeloXPlaybackModePreferences.setAutoMixBoolean(context, "automix_tempo_matching", it)
            refresh()
        }
        if (settings.tempoMatching) {
            val adjustmentOptions = listOf(.02f, .05f, .08f, .10f)
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_max_tempo_adjustment),
                selected = adjustmentOptions.minByOrNull { kotlin.math.abs(settings.maxTempoAdjustment - it) } ?: .05f,
                items = adjustmentOptions.map { it to "${(it * 100).roundToInt()}%" },
                onSelected = { MeloXPlaybackModePreferences.setAutoMixFloat(context, "automix_max_tempo_adjustment", it); refresh() },
                grouped = true,
            )
        }
    }
    }
    if (showSmartQueueIntro) {
        MeloXGlassDialog(visible = true, onDismiss = { showSmartQueueIntro = false }) {
            Text(stringResource(R.string.settings_smart_queue), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.settings_smart_queue_intro))
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.settings_smart_queue_rules), fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.settings_smart_queue_rule_closest))
            Text(stringResource(R.string.settings_smart_queue_rule_unique))
            Text(stringResource(R.string.settings_smart_queue_rule_background))
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) { showSmartQueueIntro = false }
                SettingsActionButton(stringResource(R.string.settings_action_enable), Modifier.weight(1f)) {
                    MeloXPlaybackModePreferences.setSmartQueue(context, true)
                    MeloXSettingsRuntime.smartQueueEnabled = true
                    MeloXSettingsPreferences.setBoolean(context, "smart_queue_intro_shown", true)
                    showSmartQueueIntro = false
                }
            }
        }
    }
}

@Composable
private fun AnalysisCacheSettings(context: android.content.Context) {
    var showClearConfirmation by remember { mutableStateOf(false) }
    SettingsGlassGroup {
        SettingsActionButton(stringResource(R.string.settings_clear_analysis_cache)) { showClearConfirmation = true }
    }
    if (showClearConfirmation) {
        MeloXGlassDialog(visible = true, onDismiss = { showClearConfirmation = false }) {
            Text(stringResource(R.string.settings_clear_analysis_cache_confirm))
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) { showClearConfirmation = false }
                SettingsActionButton(stringResource(R.string.settings_privacy_clear_confirm), Modifier.weight(1f)) {
                    MeloXAudioAnalysisPreferences.clearAll(context)
                    showClearConfirmation = false
                }
            }
        }
    }
}

@Composable
private fun PlayerAppearanceSettings(context: android.content.Context) {
    val scope = rememberCoroutineScope()
    // Selecting "custom image" must not persist until an image actually
    // imports; otherwise cancelling the picker leaves an image-less mode.
    val restoreArtworkModeIfCustomImageEmpty: () -> Unit = {
        if (MeloXSettingsRuntime.playerBackgroundMode == MeloXPlayerBackgroundMode.CustomImage &&
            MeloXSettingsRuntime.customBackgroundPath == null
        ) {
            MeloXSettingsPreferences.setString(
                context,
                "player_background_mode",
                MeloXPlayerBackgroundMode.BlurredArtwork.name,
            )
        }
    }
    val pickCustomBackground = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) {
            restoreArtworkModeIfCustomImageEmpty()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                MeloXCustomBackgroundStore.import(context, uri)
            }
            if (imported == null) {
                Toast.makeText(context, R.string.settings_custom_background_failed, Toast.LENGTH_SHORT).show()
                restoreArtworkModeIfCustomImageEmpty()
            } else {
                MeloXSettingsPreferences.setString(context, "player_custom_background_path", imported)
                MeloXSettingsPreferences.setString(
                    context,
                    "player_background_mode",
                    MeloXPlayerBackgroundMode.CustomImage.name,
                )
            }
        }
    }
    val pickCustomBackgroundImage: () -> Unit = {
        pickCustomBackground.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }
    Text(
        stringResource(R.string.settings_page_appearance),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f),
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
    )
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_page_appearance),
            selected = MeloXSettingsRuntime.pageAppearance,
            items = listOf(
                MeloXPageAppearance.MeloX to stringResource(R.string.settings_page_appearance_melox),
                MeloXPageAppearance.Sonify to stringResource(R.string.settings_page_appearance_sonify),
            ),
            onSelected = {
                MeloXSettingsPreferences.setString(context, "page_appearance", it.name)
            },
            grouped = true,
        )
        GlassStyleSettings()
    }
    Spacer(Modifier.height(18.dp))
    RecordPreferences()
    Spacer(Modifier.height(18.dp))
    ScenePreferences()
    Spacer(Modifier.height(18.dp))
    IconPreferences()
    Spacer(Modifier.height(18.dp))
    // ★ 2026-12 动画档位改造：
    //   · selected 直接读全局 Compose 状态 [LanyinMotionGlobal.tier]（删除了此前的本地
    //     remember 状态）：切档即写全局 ⇒ 全 app 所有读档位的组合点立刻重组生效；
    //   · 选项文案改短（「流畅/均衡/省电」，修复下拉字体显示异常），当前档效果
    //     另起一行小字说明。
    val motionTier = LanyinMotionGlobal.tier
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = "一镜到底动画曲线",
            selected = MeloXSettingsRuntime.transitionCurve,
            items = com.lladlam.melox.ui.animation.TransitionCurve.entries.map { it to it.label },
            onSelected = { MeloXSettingsPreferences.setString(context, "transition_curve", it.name) },
            grouped = true,
        )
        MeloXSettingsDropdown(
            title = "动画档位",
            selected = motionTier,
            items = listOf(
                LanyinMotionTier.High to "流畅",
                LanyinMotionTier.Mid to "均衡",
                LanyinMotionTier.Low to "省电",
            ),
            onSelected = {
                LanyinPerformance.store(context, it, manual = true)
                LanyinMotionGlobal.tier = it
            },
            grouped = true,
        )
    }
    Text(
        text = when (motionTier) {
            LanyinMotionTier.High -> "流畅：全量动画 · 460ms 转场 · 流光 + 玻璃折射"
            LanyinMotionTier.Mid -> "均衡：转场时长 0.85 倍"
            LanyinMotionTier.Low -> "省电：转场时长 0.7 倍 · 关闭流光 · 液态玻璃回落应用自带毛玻璃 · 关闭按钮触感"
        },
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f),
        modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp),
    )
    Spacer(Modifier.height(10.dp))
    SettingsExternalToggleRow(
        title = stringResource(R.string.settings_frosted_glass),
        value = MeloXSettingsRuntime.frostedGlassEnabled,
        onValueChange = { MeloXSettingsPreferences.setBoolean(context, "player_frosted_glass", it) },
    )
    Text(
        "磨砂开启时暂停玻璃折射。关闭后会恢复上次选择的玻璃样式和调节值。",
        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .56f),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
    Spacer(Modifier.height(18.dp))
    // 独立的「展开 / 收起动画」分类：与背景、玻璃等外观项并列，
    // 不再混在「播放」页里。
    Text(
        stringResource(R.string.settings_section_transition),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f),
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
    )
    // ⚠ 档位值与文案都取自 `MeloXPlayerTransitionDurationTier`（单一真源），
    //   标签必须先在 Composable 作用域取好（label 是普通 (Int) -> String）。
    val transitionDurationLabels = meloXTransitionDurationLabels()
    LyricsChoiceSetting(
        context,
        stringResource(R.string.settings_player_transition_duration),
        // ⚠ 不能直接用裸 getInt：运行时的旧默认迁移在
        //   `playerTransitionDurationMs()` 里，两条路径不同源会导致
        //   「设置显示没变、实际已变」。
        key = MeloXSettingsPreferences.KEY_PLAYER_TRANSITION_DURATION_MS,
        selectedProvider = { MeloXSettingsPreferences.playerTransitionDurationMs(context) },
        values = MeloXPlayerTransitionDurationTier.allMillis,
    ) { ms -> transitionDurationLabels[ms] ?: ms.toString() }
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_player_background),
            selected = MeloXSettingsRuntime.playerBackgroundMode,
            items = listOf(
                MeloXPlayerBackgroundMode.FlowingLight to stringResource(R.string.settings_bg_flowing_light),
                MeloXPlayerBackgroundMode.AppleLyrics to stringResource(R.string.settings_bg_apple_lyrics),
                MeloXPlayerBackgroundMode.BlurredArtwork to stringResource(R.string.settings_bg_blurred_artwork),
                MeloXPlayerBackgroundMode.CustomImage to stringResource(R.string.settings_bg_custom_image),
            ),
            onSelected = { mode ->
                if (mode == MeloXPlayerBackgroundMode.CustomImage &&
                    MeloXSettingsRuntime.customBackgroundPath == null
                ) {
                    // Persist the mode only after import succeeds (in the
                    // picker callback); cancelling keeps the old background.
                    pickCustomBackgroundImage()
                } else {
                    MeloXSettingsPreferences.setString(context, "player_background_mode", mode.name)
                }
            },
            grouped = true,
        )
        if (MeloXSettingsRuntime.playerBackgroundMode == MeloXPlayerBackgroundMode.CustomImage) {
            val customBackgroundPath = MeloXSettingsRuntime.customBackgroundPath
            MeloXIosListRow(
                title = stringResource(
                    if (customBackgroundPath == null) {
                        R.string.settings_custom_background_pick
                    } else {
                        R.string.settings_custom_background_change
                    },
                ),
                leading = {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (customBackgroundPath == null) {
                            MeloXSymbolIcon(
                                MeloXSymbol.Plus,
                                Modifier.size(18.dp),
                                MaterialTheme.colorScheme.onSurface.copy(alpha = .55f),
                            )
                        } else {
                            AsyncImage(
                                model = File(customBackgroundPath),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                },
                onClick = pickCustomBackgroundImage,
            )
            if (customBackgroundPath != null) {
                MeloXIosListRow(
                    title = stringResource(R.string.settings_custom_background_remove),
                    onClick = {
                        MeloXCustomBackgroundStore.delete(context, customBackgroundPath)
                        MeloXSettingsPreferences.setString(context, "player_custom_background_path", "")
                        MeloXSettingsPreferences.setString(
                            context,
                            "player_background_mode",
                            MeloXPlayerBackgroundMode.BlurredArtwork.name,
                        )
                    },
                )
            }
        }
        // 流光背景专属调参：只在「取色流动光影」模式下出现（上游 0.6.2 d9b0714，
        // 标签按本地惯例写死中文，不走 stringResource）。
        if (MeloXSettingsRuntime.playerBackgroundMode == MeloXPlayerBackgroundMode.FlowingLight) {
            PreferenceFloatSlider(
                context,
                stringResource(R.string.settings_flowing_speed),
                "player_flowing_speed",
                1f,
                .25f..2f,
                6,
            ) { "%.2fx".format(it) }
            PreferenceFloatSlider(
                context,
                stringResource(R.string.settings_flowing_saturation),
                "player_flowing_saturation",
                1f,
                0f..2f,
                19,
            ) { "${(it * 100).roundToInt()}%" }
            PreferenceFloatSlider(
                context,
                stringResource(R.string.settings_flowing_brightness),
                "player_flowing_brightness",
                1f,
                .4f..1.6f,
                11,
            ) { "${(it * 100).roundToInt()}%" }
            // 自动混音时把饱和度与速度平滑推到 2.00x，混音结束再缓回。
            SettingsToggleRow(
                context,
                stringResource(R.string.settings_flowing_mix_boost),
                "player_flowing_mix_boost",
                false,
                grouped = true,
            )
        }
        SettingsToggleRow(context, stringResource(R.string.settings_background_isolation), "player_background_isolation", true, stringResource(R.string.settings_background_isolation_note), grouped = true)
        LyricsChoiceSetting(context, stringResource(R.string.settings_background_fps), "lyrics_background_frame_rate", 24, listOf(15, 24, 30, 45, 60), grouped = true) { value ->
            when (value) {
                15 -> "15 FPS · 省电"
                24 -> "24 FPS · 省电"
                30 -> "30 FPS · 均衡"
                else -> "$value FPS · 推荐"
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_reduce_motion), "reduce_motion", false, stringResource(R.string.settings_reduce_motion_note), grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_artwork_motion), "player_artwork_motion", true, grouped = true)
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_screen_awake_scope),
            selected = MeloXSettingsRuntime.screenAwakeMode,
            items = listOf(
                MeloXScreenAwakeMode.Disabled to stringResource(R.string.settings_skyline_off),
                MeloXScreenAwakeMode.Player to stringResource(R.string.settings_awake_player),
                MeloXScreenAwakeMode.Lyrics to stringResource(R.string.settings_awake_lyrics),
                MeloXScreenAwakeMode.HiddenLyricsInterface to stringResource(R.string.settings_awake_hidden_lyrics),
            ),
            onSelected = { MeloXSettingsPreferences.setString(context, "player_screen_awake_mode", it.name) },
            grouped = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_immersive_playback),
            "immersive_playback",
            false,
            stringResource(R.string.settings_immersive_playback_note),
            grouped = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_bottom_bar_lock_dark),
            "bottom_bar_lock_dark_in_dark_mode",
            true,
            stringResource(R.string.settings_bottom_bar_lock_dark_note),
            grouped = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_library_playlist_search_hidden),
            "library_playlist_search_hidden",
            false,
            stringResource(R.string.settings_library_playlist_search_hidden_note),
            grouped = true,
        )

    }
}

@Composable
private fun LyricsSettings(
    context: android.content.Context,
    source: MusicSource,
    onOpenSubRoute: ((SettingsRoute) -> Unit)? = null,
) {
    var lyricsStyle by remember { mutableStateOf(MeloXSettingsRuntime.lyricsStyle) }
    // Eva/TextPV are kept in the codebase for compatibility, but the visible
    // appearance picker exposes the MeloX and Sonify Apple Music renderers.
    LaunchedEffect(Unit) {
        if (lyricsStyle !in setOf(MeloXLyricsStyle.AppleMusic, MeloXLyricsStyle.SonifyAppleMusic)) {
            lyricsStyle = MeloXLyricsStyle.AppleMusic
            MeloXSettingsPreferences.setString(context, "lyrics_style", MeloXLyricsStyle.AppleMusic.name)
        }
    }
    SettingsGlassGroup {
        com.lladlam.melox.ui.player.SongLyricOptions()
    }
    // Group 1: 歌词样式-歌词渲染质量-逐字歌词-普通LRC-点击跳转-长按分享-间奏倒计时-自动跟随-手动滚动恢复-减弱动画
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_lyrics_appearance),
            selected = lyricsStyle,
            items = listOf(
                MeloXLyricsStyle.AppleMusic to stringResource(R.string.settings_lyrics_appearance_melox),
                MeloXLyricsStyle.SonifyAppleMusic to stringResource(R.string.settings_lyrics_appearance_apple_music),
            ),
            onSelected = { lyricsStyle = it; MeloXSettingsPreferences.setString(context, "lyrics_style", it.name) },
            grouped = true,
        )
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_lyrics_rendering),
            selected = MeloXSettingsRuntime.lyricRenderingQuality,
            items = listOf(
                MeloXLyricsRenderingQuality.Low to stringResource(R.string.settings_lyrics_quality_low),
                MeloXLyricsRenderingQuality.Balanced to stringResource(R.string.settings_lyrics_quality_balanced),
                MeloXLyricsRenderingQuality.High to stringResource(R.string.settings_lyrics_quality_high),
            ),
            onSelected = { MeloXSettingsPreferences.setString(context, "lyrics_rendering_quality", it.name) },
            grouped = true,
        )
        SettingsExternalToggleRow(
            title = "非当前歌词模糊",
            value = MeloXSettingsRuntime.lyricBlurEnabled,
            grouped = true,
        ) { enabled -> MeloXSettingsPreferences.setBoolean(context, "lyrics_non_current_blur", enabled) }
        if (MeloXSettingsRuntime.lyricBlurEnabled) {
            MeloXSettingsDropdown(
                title = "模糊强度",
                selected = MeloXSettingsRuntime.lyricBlurStrength,
                items = listOf(.5f, .8f, 1f, 1.25f, 1.5f).map { it to "${(it * 100).roundToInt()}%" },
                onSelected = { MeloXSettingsPreferences.setFloat(context, "lyrics_blur_strength", it) },
                grouped = true,
            )
        }
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_auto_select), "lyrics_auto_select", true, grouped = true)
        if (MeloXSettingsRuntime.automaticLyricSelectionEnabled) {
            val sources = globalLyricSources
            MeloXSettingsDropdown(
                title = "歌词搜索来源",
                selected = sources.firstOrNull { it.first == MeloXSettingsRuntime.lyricLookup }?.first ?: "Auto",
                items = sources,
                onSelected = { MeloXSettingsPreferences.setString(context, "lyrics_lookup", it) },
                grouped = true,
            )
        }
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_word_by_word), "lyrics_word_by_word", true, grouped = true)
        SettingsToggleRow(context, "对唱与和声分栏", "lyrics_vocal_layout", true,
            "按声部左右排布，合唱居中。长按歌词可为这首歌校正分唱。", grouped = true)
        SettingsToggleRow(context, "未标注的多人歌曲交替显示", "lyrics_estimate_sides", true,
            "没有分唱标记时，根据演唱者信息左右交替，不推断具体歌手。", grouped = true)
        SettingsToggleRow(context, "识别括号和声", "lyrics_qq_bracket_backing", true,
            "在分栏模式下识别行内和整行括号中的伴唱，保留原有时间。", grouped = true)
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_lyrics_recognition_fallback),
            "lyrics_recognition_fallback",
            false,
            stringResource(R.string.settings_lyrics_recognition_fallback_note),
            grouped = true,
        )
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_pseudo_timing), "lyrics_pseudo_timing", false, stringResource(R.string.settings_lyrics_pseudo_timing_note), grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_tap_seek), "lyrics_tap_seek", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_long_press_share), "lyrics_long_press_share", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_interlude), "lyrics_interlude_countdown", true, stringResource(R.string.settings_lyrics_interlude_note), grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_auto_follow), "lyrics_auto_follow", true, grouped = true)
        LyricsChoiceSetting(context, stringResource(R.string.settings_lyrics_follow_delay), "lyrics_follow_delay_ms", 3_000, listOf(1_500, 3_000, 5_000, 8_000), grouped = true) { "${it / 1_000f} 秒" }
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_reduce_motion), "lyrics_reduce_motion", false, stringResource(R.string.settings_lyrics_reduce_motion_note), grouped = true)
    }
    // Group 2: 显示翻译-翻译歌词大小-翻译歌词亮度
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_show_translation), "lyrics_translation", true, grouped = true)
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_translation_size), "lyrics_translation_font_scale", .65f, listOf(.5f, .55f, .6f, .65f, .7f, .75f, .8f), grouped = true) { "${(it * 100).roundToInt()}%" }
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_translation_brightness), "lyrics_translation_opacity", .9f, listOf(.4f, .5f, .6f, .7f, .8f, .9f), grouped = true) { "${(it * 100).roundToInt()}%" }
        LyricsStringChoiceSetting(
            context, stringResource(R.string.settings_translation_scope), "lyrics_translation_display_mode",
            MeloXLyricAnnotationDisplayMode.AllLines.name, MeloXLyricAnnotationDisplayMode.entries.map { it.name }, grouped = true,
        ) { if (it == MeloXLyricAnnotationDisplayMode.FocusedLine.name) "仅当前播放行" else "全部歌词行" }
        SettingsToggleRow(context, stringResource(R.string.settings_show_romanization), "lyrics_romanization", false, grouped = true)
        LyricsStringChoiceSetting(
            context, stringResource(R.string.settings_romanization_scope), "lyrics_romanization_display_mode",
            MeloXLyricAnnotationDisplayMode.FocusedLine.name, MeloXLyricAnnotationDisplayMode.entries.map { it.name }, grouped = true,
        ) { if (it == MeloXLyricAnnotationDisplayMode.FocusedLine.name) "仅当前播放行" else "全部歌词行" }
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_romanization_size), "lyrics_romanization_font_scale", .65f, listOf(.5f, .55f, .6f, .65f, .7f, .75f, .8f), grouped = true) { "${(it * 100).roundToInt()}%" }
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_romanization_brightness), "lyrics_romanization_opacity", .9f, listOf(.4f, .5f, .6f, .7f, .8f, .9f), grouped = true) { "${(it * 100).roundToInt()}%" }
    }

    // Group 3: 歌词提前量-提前量同时应用于逐字高亮-歌词刷新率-歌词字号-歌词字重-抬升方式
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        LyricsChoiceSetting(context, stringResource(R.string.settings_lyrics_advance), "lyrics_advance_ms", 0, listOf(-1_000, -500, -200, 0, 200, 500, 1_000, 2_000, 5_000), grouped = true) { value ->
            if (value == 0) "同步" else if (value > 0) "提前 ${value}ms" else "延后 ${-value}ms"
        }
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_advance_words), "lyrics_advance_word_by_word", false, grouped = true)
        LyricsChoiceSetting(context, stringResource(R.string.settings_lyrics_refresh_rate), "lyrics_refresh_rate", 60, listOf(30, 60, 90, 120), grouped = true) { "$it FPS" }
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_lyrics_font_size), "lyrics_font_scale", 1f, listOf(.85f, 1f, 1.12f, 1.25f), grouped = true) { "${(it * 100).roundToInt()}%" }
        LyricsStringChoiceSetting(
            context, stringResource(R.string.settings_lyrics_font_weight), "lyrics_font_weight", MeloXLyricsFontWeight.Heavy.name,
            MeloXLyricsFontWeight.entries.map { it.name }, grouped = true,
        ) { value ->
            when (MeloXLyricsFontWeight.valueOf(value)) {
                MeloXLyricsFontWeight.Light -> "细体"
                MeloXLyricsFontWeight.Regular -> "常规"
                MeloXLyricsFontWeight.Medium -> "中等"
                MeloXLyricsFontWeight.SemiBold -> "半粗体"
                MeloXLyricsFontWeight.Bold -> "粗体"
                MeloXLyricsFontWeight.Heavy -> "特粗体"
            }
        }
        LyricsStringChoiceSetting(
            context, stringResource(R.string.settings_lyrics_lift), "lyrics_lift_mode", MeloXLyricsGroupingMode.Character.name,
            MeloXLyricsGroupingMode.entries.map { it.name }, grouped = true,
        ) { if (it == MeloXLyricsGroupingMode.Word.name) "按词抬升" else "按字抬升" }
    }

    // Group 4: 长音识别方式-逐字歌词光效-仅长音显示光晕-逐字光晕-长音延展-长音判定时长-行间距-远近模糊
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        LyricsStringChoiceSetting(
            context, stringResource(R.string.settings_long_tone_detection), "lyrics_long_tone_detection", MeloXLyricsGroupingMode.Character.name,
            MeloXLyricsGroupingMode.entries.map { it.name }, grouped = true,
        ) { if (it == MeloXLyricsGroupingMode.Word.name) "按词识别" else "按字识别" }
        SettingsToggleRow(context, stringResource(R.string.settings_lyrics_glow), "lyrics_glow_enabled", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_glow_long_tones_only), "lyrics_glow_long_tones_only", true, grouped = true)
        LyricsFloatChoiceSetting(context, "逐字光晕", "lyrics_glow_strength", 1f, listOf(0f, .6f, 1f, 1.4f), grouped = true) { if (it == 0f) "关闭" else "${(it * 100).roundToInt()}%" }
        LyricsFloatChoiceSetting(context, "长音延展", "lyrics_long_tone_strength", 1f, listOf(0f, .6f, 1f, 1.4f), grouped = true) { if (it == 0f) "关闭" else "${(it * 100).roundToInt()}%" }
        LyricsChoiceSetting(context, stringResource(R.string.settings_long_tone_threshold), "lyrics_long_tone_threshold_ms", 950, listOf(300, 500, 700, 950, 1_200, 1_500), grouped = true) { "${it / 1000f} 秒" }
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_line_spacing), "lyrics_spacing_scale", 1f, listOf(.8f, 1f, 1.2f, 1.4f), grouped = true) { "${(it * 100).roundToInt()}%" }
    }

    // Group 5: 当前行放大-未播放文字亮度-控制栏自动隐藏-滚动隐藏UI阈值
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_focus_scale), "lyrics_focus_scale", 1.02f, listOf(1f, 1.02f, 1.04f, 1.08f), grouped = true) { "${(it * 100).roundToInt()}%" }
        LyricsFloatChoiceSetting(context, stringResource(R.string.settings_inactive_opacity), "lyrics_inactive_opacity", .42f, listOf(.3f, .42f, .5f, .6f), grouped = true) { "${(it * 100).roundToInt()}%" }
        LyricsChoiceSetting(context, stringResource(R.string.settings_controls_auto_hide), "lyrics_interface_auto_hide_ms", MeloXSettingsRuntime.DefaultLyricHideMs, (3..15).map { it * 1_000 }, grouped = true) { "${it / 1_000} 秒" }
        LyricsChoiceSetting(context, stringResource(R.string.settings_scroll_hide_threshold), "lyrics_scroll_hide_threshold_dp", 200, listOf(40, 80, 120, 160, 200, 240), grouped = true) { "$it dp" }
    }

    // Group 6: 启用位移回弹-启用升格回弹-升格回弹时长-焦点回弹时长
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_cascade_bounce_enabled), "lyrics_cascade_bounce_enabled", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_scale_bounce_enabled), "lyrics_scale_bounce_enabled", true, grouped = true)
        LyricsChoiceSetting(context, stringResource(R.string.settings_scale_bounce_duration), "lyrics_scale_bounce_duration_ms", 580, listOf(150, 250, 350, 450, 580, 700, 800), grouped = true) { "${it}ms" }
        LyricsChoiceSetting(context, "焦点回弹时长", "lyrics_focus_color_lead_ms", 0, listOf(-300, -200, -100, -50, 0, 50, 100, 200, 300), grouped = true) { if (it == 0) "同步" else "${it}ms" }
    }

    // Group 7: 最大回弹弹性-回弹强度梯度-升格回弹弹性
    Spacer(Modifier.height(10.dp))
    PreferenceFloatSlider(context, stringResource(R.string.settings_max_cascade_bounce), "lyrics_cascade_bounce", .26f, 0f..8f / 10f, 79) { "${(it * 100).roundToInt()}%" }
    PreferenceFloatSlider(context, stringResource(R.string.settings_bounce_gradient), "lyrics_cascade_bounce_gradient", .85f, 0f..1f, 99) { "${(it * 100).roundToInt()}%" }
    PreferenceFloatSlider(context, stringResource(R.string.settings_scale_bounce_amount), "lyrics_scale_bounce", .32f, 0f..5f / 10f, 49) { "${(it * 100).roundToInt()}%" }

    // Group 8: 高光渐变宽度-渐变削减程度
    Spacer(Modifier.height(10.dp))
    PreferenceFloatSlider(context, stringResource(R.string.settings_highlight_width), "lyrics_highlight_gradient_width", .7f, .4f..3f, 25) { "%.1f 字宽".format(it) }
    PreferenceFloatSlider(context, stringResource(R.string.settings_gradient_reduction), "lyrics_highlight_gradient_reduction", .65f, 0f..1f, 19) { "${(it * 100).roundToInt()}%" }

    // Group 9: 焦点垂直位置-默认逐句模糊加强-隐藏UI逐句模糊加强-非焦点歌词变暗
    Spacer(Modifier.height(10.dp))
    PreferenceFloatSlider(context, stringResource(R.string.settings_focus_position), "lyrics_focus_position", .25f, .05f..8f / 10f, 74) { "距顶部 ${(it * 100).roundToInt()}%" }
    if (MeloXSettingsRuntime.lyricBlurEnabled) {
        PreferenceFloatSlider(context, stringResource(R.string.settings_distance_blur), "lyrics_distance_blur_scale", 1.05f, 0f..1.5f, 29) { "${(it * 100).roundToInt()}%" }
        PreferenceFloatSlider(context, stringResource(R.string.settings_hidden_blur), "lyrics_hidden_blur_scale", .85f, 0f..1.5f, 29) { "${(it * 100).roundToInt()}%" }
    }
    PreferenceFloatSlider(context, stringResource(R.string.settings_dim_amount), "lyrics_dim_amount", 1f, 0f..1f, 49) { "${(it * 100).roundToInt()}%" }

    // Group 10: 基础拖尾延迟-逐句拖尾增量-后续歌词启动延迟-拖尾追赶节奏-追赶速度梯度-位移收束时长
    Spacer(Modifier.height(10.dp))
    PreferenceFloatSlider(context, stringResource(R.string.settings_cascade_delay), "lyrics_cascade_delay_ms", 21f, 0f..100f, 99) { "${it.toInt()} ms" }
    PreferenceFloatSlider(context, stringResource(R.string.settings_cascade_delay_increase), "lyrics_cascade_delay_increase_ms", 5f, 0f..100f, 99) { "${it.toInt()} ms/句" }
    PreferenceFloatSlider(context, stringResource(R.string.settings_following_delay), "lyrics_cascade_following_delay_ms", 30f, 0f..200f, 199) { "${it.toInt()} ms" }
    PreferenceFloatSlider(context, stringResource(R.string.settings_catch_up_ratio), "lyrics_cascade_catch_up_ratio", .97f, .5f..1f, 49) { "${(it * 100).roundToInt()}%" }
    PreferenceFloatSlider(context, stringResource(R.string.settings_chase_gradient), "lyrics_cascade_chase_gradient", .70f, 0f..1f, 99) { "${(it * 100).roundToInt()}%" }
    PreferenceFloatSlider(context, stringResource(R.string.settings_cascade_duration), "lyrics_cascade_duration_ms", 740f, 200f..1_200f, 99) { "%.2f 秒".format(it / 1_000f) }

    // Group 11: 瞬移阈值
    Spacer(Modifier.height(10.dp))
    PreferenceFloatSlider(context, stringResource(R.string.settings_snap_threshold), "lyrics_snap_threshold_ms", 260f, 50f..500f, 89) { "${it.toInt()} ms" }

    // Group 12: 系统歌词显示、悬浮窗歌词入口
    Spacer(Modifier.height(10.dp))
    MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
        Box(
            Modifier
                .fillMaxWidth()
                .meloXMorphOrigin(
                    key = "settings_sub_${SettingsRoute.SystemPlayback.name}",
                    sourceCornerRadius = 14.dp,
                    pressScale = 0.985f,
                ),
        ) {
            MeloXIosListRow(
                title = stringResource(R.string.settings_route_system_playback),
                chevronTint = com.lladlam.melox.ui.theme.meloXAccent(),
                onClick = {
                    if (onOpenSubRoute != null) onOpenSubRoute(SettingsRoute.SystemPlayback)
                    else MeloXSettingsDetailActivity.launch(context, SettingsRoute.SystemPlayback, source)
                },
                showTopSeparator = false,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .meloXMorphOrigin(
                    key = "settings_sub_${SettingsRoute.FloatingLyrics.name}",
                    sourceCornerRadius = 14.dp,
                    pressScale = 0.985f,
                ),
        ) {
            MeloXIosListRow(
                title = stringResource(R.string.settings_route_floating),
                chevronTint = com.lladlam.melox.ui.theme.meloXAccent(),
                onClick = {
                    if (onOpenSubRoute != null) onOpenSubRoute(SettingsRoute.FloatingLyrics)
                    else MeloXSettingsDetailActivity.launch(context, SettingsRoute.FloatingLyrics, source)
                },
                showTopSeparator = true,
            )
        }
    }
}

@Composable
private fun LyricsStringChoiceSetting(
    context: android.content.Context,
    title: String,
    key: String,
    default: String,
    values: List<String>,
    grouped: Boolean = false,
    label: (String) -> String,
) {
    val groupRowIndex = LocalSettingsGroupRowIndex.current
    val showSep = remember(grouped) { if (grouped) groupRowIndex.intValue++.let { it > 0 } else false }
    var selected by remember(key) { mutableStateOf(MeloXSettingsPreferences.string(context, key, default)) }
    MeloXSettingsDropdown(
        title = title,
        selected = selected,
        items = values.map { it to label(it) },
        onSelected = {
            selected = it
            MeloXSettingsPreferences.setString(context, key, it)
        },
        grouped = grouped,
        showTopSeparator = showSep,
    )
    if (!grouped) Spacer(Modifier.height(10.dp))
}

@Composable
private fun LyricsChoiceSetting(
    context: android.content.Context,
    title: String,
    key: String,
    default: Int,
    values: List<Int>,
    grouped: Boolean = false,
    label: (Int) -> String,
) = LyricsChoiceSetting(
    context = context,
    title = title,
    key = key,
    selectedProvider = { MeloXSettingsPreferences.int(context, key, default) },
    values = values,
    grouped = grouped,
    label = label,
)

/**
 * 播放器时长的**文字档位表**：`millis → 显示文案`。
 *
 * ⚠⚠ 2026-10-29：设置页**不再显示 ms 数值**，改用文字档位
 *   （Very fast / Fast / Standard / Slow / Very slow）。
 *
 * ### 为什么单独抽一个函数
 * `stringResource` 是 `@Composable`，**只能在 Composable 作用域里调用**；
 * 而 `LyricsChoiceSetting` 的 `label` 是普通函数类型 `(Int) -> String` ⇒
 * 不能在里面现取文案，必须**先在 Composable 里解析好**再传进去。
 *
 * ### 为什么文案跟着枚举走
 * 档位**数值**与档位**文案**必须同源（同一个 `MeloXPlayerTransitionDurationTier`），
 * 否则就会出现老 bug：「**不要实际变，设置显示没变**」——
 * 数值改了文案没改（或反之）⇒ 显示与实际对不上。
 */
@Composable
private fun meloXTransitionDurationLabels(): Map<Int, String> {
    val labels = LinkedHashMap<Int, String>(MeloXPlayerTransitionDurationTier.entries.size)
    for (tier in MeloXPlayerTransitionDurationTier.entries) {
        labels[tier.millis] = stringResource(tier.labelRes)
    }
    return labels
}

/**
 * `selectedProvider` 重载（2026-10-03）。
 *
 * ⚠ 为什么要它：原先本函数内部固定用 `MeloXSettingsPreferences.int(context, key, default)`
 *   读取选中项，而 `int()` 是**裸 `getInt`、不做任何迁移**。
 *   当某项setting 的默认值需要跨版本迁移时（`player_transition_duration_ms`
 *   默认经历过 `360 → 240`（v1，已废弃）与 `240 → 360`（v2，当前）两轮），
 *   运行时的迁移在别处、设置页这条路径不迁移 ⇒
 *   **「实际时长已变、设置显示没变」**（用户报障原话）。
 *   ⇒ 让调用方注入 `selectedProvider`，把「读到的值」与「显示的值」**锁成同一个来源**。
 */
@Composable
private fun LyricsChoiceSetting(
    context: android.content.Context,
    title: String,
    key: String,
    selectedProvider: () -> Int,
    values: List<Int>,
    grouped: Boolean = false,
    label: (Int) -> String,
) {
    val groupRowIndex = LocalSettingsGroupRowIndex.current
    val effectiveShowTopSeparator = remember(grouped) { if (grouped) groupRowIndex.intValue++.let { it > 0 } else false }
    // ⚠ 不用 remember 缓存：`selectedProvider` 可能每次读取都做一次迁移+写回
    //   （那正是我们要的：进设置页即完成迁移，显示立刻是新值）。
    var selected by remember(key) { mutableStateOf(selectedProvider()) }
    MeloXSettingsDropdown(
        title = title,
        selected = selected,
        items = values.map { it to label(it) },
        onSelected = {
            selected = it
            MeloXSettingsPreferences.setInt(context, key, it)
        },
        grouped = grouped,
        showTopSeparator = effectiveShowTopSeparator,
    )
    if (!grouped) Spacer(Modifier.height(10.dp))
}

@Composable
private fun LyricsFloatChoiceSetting(
    context: android.content.Context,
    title: String,
    key: String,
    default: Float,
    values: List<Float>,
    grouped: Boolean = false,
    label: (Float) -> String,
) {
    val groupRowIndex = LocalSettingsGroupRowIndex.current
    val effectiveShowTopSeparator = remember(grouped) { if (grouped) groupRowIndex.intValue++.let { it > 0 } else false }
    var selected by remember(key) { mutableStateOf(MeloXSettingsPreferences.float(context, key, default)) }
    val selectedValue = values.minByOrNull { kotlin.math.abs(selected - it) } ?: default
    MeloXSettingsDropdown(
        title = title,
        selected = selectedValue,
        items = values.map { it to label(it) },
        onSelected = {
            selected = it
            MeloXSettingsPreferences.setFloat(context, key, it)
        },
        grouped = grouped,
        showTopSeparator = effectiveShowTopSeparator,
    )
    if (!grouped) Spacer(Modifier.height(10.dp))
}

@Composable
private fun SettingsFloatSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    label: (Float) -> String = { "${(it * 100).roundToInt()}%" },
    onValueChange: (Float) -> Unit,
) {
    // Show the value the finger is currently on while dragging; the setting is
    // still only committed once the drag ends.
    var draggingValue by remember { mutableStateOf<Float?>(null) }
    val shownValue = draggingValue ?: value
    Row(
        // Match MeloXIosListRow's 16dp gutter so the label lines up with the
        // neighbouring setting titles.
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
        Text(label(shownValue), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .58f))
    }
    MeloXLiquidSlider(
        value = value,
        onValueChange = onValueChange,
        onTransientValueChange = { draggingValue = it },
        onValueChangeFinished = { draggingValue = null },
        valueRange = range,
        stepSize = if (steps > 0) (range.endInclusive - range.start) / (steps + 1) else 0f,
        visibilityThreshold = 0.001f,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp),
    )
}

@Composable
internal fun PreferenceFloatSlider(
    context: android.content.Context,
    title: String,
    key: String,
    default: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    label: (Float) -> String,
) {
    var value by remember(key) { mutableStateOf(MeloXSettingsPreferences.float(context, key, default)) }
    SettingsFloatSlider(title, value, range, steps, label) {
        value = it
        MeloXSettingsPreferences.setFloat(context, key, it)
    }
}

@Composable
private fun ContentFeatureSettings(context: android.content.Context) {
    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_podcasts), "feature_podcasts", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_feature_history), "feature_history", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_downloads), "feature_downloads", true, stringResource(R.string.settings_feature_downloads_note), grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_feature_cloud), "feature_cloud_music", true, stringResource(R.string.settings_feature_cloud_note), grouped = true)
    }
}

@Composable
private fun MessagesSettings(context: android.content.Context) {
    val ops = remember(context) {
        NeteaseMusicOperationsClient(cookieProvider = { NeteaseSessionStore.readCookie(context) })
    }
    val account = remember(context) {
        NeteaseSearchClient(cookieProvider = { NeteaseSessionStore.readCookie(context) })
    }
    val scope = rememberCoroutineScope()
    var contacts by remember { mutableStateOf<List<MeloXMessageContact>>(emptyList()) }
    var selected by remember { mutableStateOf<MeloXMessageContact?>(null) }
    var messages by remember { mutableStateOf<List<MeloXPrivateMessage>>(emptyList()) }
    var currentUserId by remember { mutableStateOf(0L) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(selected?.id, reload) {
        busy = true
        error = null
        runCatching {
            val profile = account.accountProfile()
            currentUserId = profile.userId
            val contact = selected
            if (contact == null) {
                val recent = ops.privateMessageConversations(profile.userId)
                val follows = ops.messageContacts(profile.userId)
                contacts = (recent + follows).filter { it.id != profile.userId }.distinctBy(MeloXMessageContact::id)
            } else {
                messages = ops.privateMessageHistory(contact.id)
            }
        }.onUiFailure { error = it.message ?: "私信读取失败" }
        busy = false
    }

    if (selected == null) {
        Text(stringResource(R.string.settings_messages_contacts), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
        Spacer(Modifier.height(8.dp))
        if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.settings_messages_loading), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp)) }
        LazyColumn(Modifier.fillMaxWidth().height(440.dp)) {
            items(contacts.take(100), key = MeloXMessageContact::id) { contact ->
                Row(
                    Modifier.fillMaxWidth().clickable { selected = contact }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(contact.avatarUrl, null, Modifier.size(42.dp).clip(CircleShape))
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(contact.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (contact.signature.isNotBlank()) Text(contact.signature, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .45f))
                    }
                    MeloXActionIcon("›", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurface.copy(alpha = .3f))
                }
            }
        }
        return
    }

    val contact = selected!!
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SettingsRoundButton("‹") { selected = null; messages = emptyList(); draft = "" }
        Spacer(Modifier.size(12.dp))
        AsyncImage(contact.avatarUrl, null, Modifier.size(38.dp).clip(CircleShape))
        Spacer(Modifier.size(10.dp))
        Text(contact.name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text(stringResource(R.string.settings_messages_refresh), Modifier.clickable { reload++ }.padding(8.dp), color = MaterialTheme.colorScheme.primary)
    }
    Spacer(Modifier.height(14.dp))
    if (busy && messages.isEmpty()) CircularProgressIndicator(Modifier.size(24.dp))
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp)) }
    LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
        items(messages.takeLast(60), key = MeloXPrivateMessage::id) { message ->
            val outgoing = message.fromUserId == currentUserId
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                if (outgoing) Spacer(Modifier.weight(.2f))
                Text(
                    message.text,
                    modifier = Modifier.background(
                        if (outgoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = .08f),
                        RoundedCornerShape(16.dp),
                    ).padding(horizontal = 12.dp, vertical = 9.dp).weight(.8f, fill = false),
                    color = if (outgoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                    fontSize = 14.sp,
                )
                if (!outgoing) Spacer(Modifier.weight(.2f))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onBackground.copy(alpha = .06f), RoundedCornerShape(22.dp)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = draft,
            onValueChange = { draft = it },
            textStyle = androidx.compose.ui.text.TextStyle(color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            decorationBox = { inner ->
                Box {
                    if (draft.isBlank()) Text(stringResource(R.string.settings_messages_compose), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
                    inner()
                }
            },
        )
        Text(
            if (busy) "…" else stringResource(R.string.settings_messages_send),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(enabled = !busy && draft.isNotBlank()) {
                val text = draft.trim()
                busy = true
                scope.launch {
                    runCatching { ops.sendPrivateText(text, contact.id) }
                        .onSuccess { draft = ""; messages = ops.privateMessageHistory(contact.id) }
                        .onUiFailure { error = it.message ?: "发送失败" }
                    busy = false
                }
            }.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ContentSettings(context: android.content.Context) {
    var area by remember { mutableStateOf(MeloXSettingsRuntime.musicArea) }
    var crossProviderFallback by remember {
        mutableStateOf(CrossProviderPlaybackPreferences.enabled(context))
    }
    var showCrossProviderFallbackNotice by remember { mutableStateOf(false) }
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val accountManager = remember(app) { ProviderAccountManager(app) }
    val providers = remember(app) { MeloXMusicProviders.create(app) }
    val migrationCandidates = remember(app) {
        accountManager.allStates().filter { state ->
            state.loggedIn &&
                state.source != MusicSource.Bilibili &&
                state.source != MusicSource.Jellyfin && (
                state.source == MusicSource.Netease ||
                    state.source == MusicSource.Local ||
                    providers[state.source] is UserLibraryCapability
                )
        }
    }
    var unifiedFavoritesEnabled by remember { mutableStateOf(MeloXUnifiedFavorites.enabled(app)) }
    var showUnifiedFavoritesSetup by remember { mutableStateOf(false) }
    var unifiedFavoritesBusy by remember { mutableStateOf(false) }
    var unifiedFavoritesNotice by remember { mutableStateOf<String?>(null) }
    var selectedMigrationSources by remember { mutableStateOf<Set<MusicSource>>(emptySet()) }
    val unifiedFavoritesRevision = MeloXUnifiedFavorites.revision
    val unifiedFavoritesCount = remember(unifiedFavoritesEnabled, unifiedFavoritesRevision) {
        if (unifiedFavoritesEnabled) MeloXUnifiedFavorites.tracks(app).size else 0
    }
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_content_area),
            selected = area,
            items = listOf("全部" to "全部", "华语" to "华语", "欧美" to "欧美", "日本" to "日本", "韩国" to "韩国"),
            onSelected = { area = it; MeloXSettingsPreferences.setString(context, "music_area", it) },
            grouped = true,
        )
        SettingsToggleRow(context, stringResource(R.string.settings_content_hq_playlists), "content_high_quality_playlist", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_content_play_count), "content_playlist_play_count", true, grouped = true)
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_content_cross_provider),
            value = crossProviderFallback,
            grouped = true,
        ) { enabled ->
            if (enabled) {
                showCrossProviderFallbackNotice = true
            } else {
                crossProviderFallback = false
                CrossProviderPlaybackPreferences.setEnabled(context, false)
            }
        }
        SettingsExternalToggleRow(
            title = stringResource(R.string.settings_unified_favorites),
            value = unifiedFavoritesEnabled,
            note = stringResource(R.string.settings_unified_favorites_note),
            grouped = true,
        ) { enabled ->
            when {
                !enabled -> {
                    unifiedFavoritesEnabled = false
                    MeloXUnifiedFavorites.setEnabled(app, false)
                }
                MeloXUnifiedFavorites.initialized(app) -> {
                    unifiedFavoritesEnabled = true
                    MeloXUnifiedFavorites.setEnabled(app, true)
                }
                else -> {
                    selectedMigrationSources = migrationCandidates.map { it.source }.toSet()
                    unifiedFavoritesNotice = null
                    showUnifiedFavoritesSetup = true
                }
            }
        }
    }
    if (unifiedFavoritesEnabled) {
        Spacer(Modifier.height(10.dp))
        SettingsInfoCard("Lunora「我喜欢」已启用 · $unifiedFavoritesCount 首。所有音源的爱心操作都会写入这个本地歌单。")
    }
    unifiedFavoritesNotice?.let {
        Spacer(Modifier.height(10.dp))
        SettingsInfoCard(it)
    }
    if (crossProviderFallback) {
        Spacer(Modifier.height(10.dp))
        SettingsInfoCard(
            stringResource(R.string.settings_content_cross_provider_active),
        )
    }
    if (showCrossProviderFallbackNotice) {
        MeloXGlassDialog(
            visible = true,
            onDismiss = { showCrossProviderFallbackNotice = false },
        ) {
            Text(stringResource(R.string.settings_content_cross_provider_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.settings_content_cross_provider_body),
                modifier = Modifier.padding(top = 10.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .72f),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Text(
                text = stringResource(R.string.settings_content_cross_provider_match),
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .72f),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Text(
                text = stringResource(R.string.settings_content_cross_provider_terms),
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .56f),
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
            MeloXLegalLinks(modifier = Modifier.padding(top = 6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) {
                    showCrossProviderFallbackNotice = false
                }
                SettingsActionButton(stringResource(R.string.settings_content_cross_provider_enable), Modifier.weight(1f)) {
                    crossProviderFallback = true
                    CrossProviderPlaybackPreferences.setEnabled(context, true)
                    showCrossProviderFallbackNotice = false
                }
            }
        }
    }
    if (showUnifiedFavoritesSetup) {
        MeloXGlassDialog(
            visible = true,
            onDismiss = { if (!unifiedFavoritesBusy) showUnifiedFavoritesSetup = false },
        ) {
            Text("创建Lunora「我喜欢」", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "选择要迁移收藏的音乐源。创建后会得到一个只存在于Lunora内的「我喜欢」歌单；之后任意音源的歌曲都可以在本地收藏到这里。",
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .72f),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 6.dp),
            ) {
                if (migrationCandidates.isEmpty()) {
                    Text(
                        "当前没有已登录且可读取收藏的音乐源；也可以先创建空歌单，之后手动收藏。",
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .58f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
                migrationCandidates.forEach { state ->
                    SettingsChoiceRow(
                        title = state.source.displayName,
                        selected = state.source in selectedMigrationSources,
                        onClick = {
                            selectedMigrationSources = if (state.source in selectedMigrationSources) {
                                selectedMigrationSources - state.source
                            } else {
                                selectedMigrationSources + state.source
                            }
                        },
                    )
                }
            }
            if (unifiedFavoritesBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("正在读取并整理收藏…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) {
                    if (!unifiedFavoritesBusy) showUnifiedFavoritesSetup = false
                }
                SettingsActionButton(
                    if (unifiedFavoritesBusy) "迁移中…" else "创建并迁移",
                    Modifier.weight(1f),
                ) {
                    if (unifiedFavoritesBusy) return@SettingsActionButton
                    unifiedFavoritesBusy = true
                    scope.launch {
                        runCatching {
                            MeloXUnifiedFavorites.initialize(app, selectedMigrationSources)
                        }.onSuccess { report ->
                            unifiedFavoritesEnabled = true
                            showUnifiedFavoritesSetup = false
                            unifiedFavoritesNotice = buildString {
                                append("已创建「我喜欢」，共 ${report.total} 首")
                                if (report.failures.isNotEmpty()) {
                                    append("。未迁移：")
                                    append(report.failures.joinToString("；") { failure ->
                                        "${failure.source.displayName}：${failure.message}"
                                    })
                                }
                            }
                        }.onUiFailure { failure ->
                            showUnifiedFavoritesSetup = false
                            unifiedFavoritesNotice = failure.message ?: "创建「我喜欢」失败"
                        }
                        unifiedFavoritesBusy = false
                    }
                }
            }
        }
    }
}

@Composable
private fun ListenTogetherSettings(context: android.content.Context) {
    val app = context.applicationContext
    val state by MeloXListenTogetherCoordinator.state(app).collectAsState()
    val room = state.room
    val scope = rememberCoroutineScope()
    val ops = remember(app) {
        NeteaseMusicOperationsClient(cookieProvider = { NeteaseSessionStore.readCookie(app) })
    }
    var invitation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    SettingsInfoCard(stringResource(R.string.settings_listen_info))
    Spacer(Modifier.height(12.dp))
    if (room == null) {
        SettingsActionButton(stringResource(R.string.settings_listen_start)) {
            if (!busy) {
                busy = true
                message = null
                scope.launch {
                    runCatching { ops.createListenTogetherRoom() }
                        .onSuccess { MeloXListenTogetherCoordinator.adoptRoom(app, it) }
                        .onUiFailure { message = it.message ?: "创建房间失败" }
                    busy = false
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        MeloXGlassTextField(
            value = invitation,
            onValueChange = { invitation = it },
            placeholder = { Text(stringResource(R.string.settings_listen_paste), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .4f)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        SettingsActionButton(stringResource(R.string.settings_listen_join)) {
            val parsed = parseNeteaseListenTogetherInvitation(invitation)
            if (parsed == null) {
                message = "邀请链接缺少房间或邀请人信息"
            } else if (!busy) {
                busy = true
                message = null
                scope.launch {
                    runCatching { ops.joinListenTogetherRoom(parsed.roomId, parsed.inviterId) }
                        .onSuccess { MeloXListenTogetherCoordinator.adoptRoom(app, it) }
                        .onUiFailure { message = it.message ?: "加入房间失败" }
                    busy = false
                }
            }
        }
    } else {
        SettingsGlassGroup {
            MeloXIosListRow(stringResource(R.string.settings_listen_room), detail = room.id, showTopSeparator = false)
            MeloXIosListRow(stringResource(R.string.settings_listen_members), detail = "${room.users.size.coerceAtLeast(1)} 人")
            room.users.forEach { user -> MeloXIosListRow(user.name) }
            MeloXIosListRow(
                stringResource(R.string.settings_listen_connection),
                detail = when (state.phase) {
                    MeloXListenTogetherCoordinator.Phase.Connected -> stringResource(R.string.settings_listen_synced)
                    MeloXListenTogetherCoordinator.Phase.Reconnecting -> stringResource(R.string.settings_listen_reconnecting)
                    MeloXListenTogetherCoordinator.Phase.Idle -> stringResource(R.string.settings_listen_resuming)
                },
            )
            MeloXIosListRow(
                title = stringResource(R.string.settings_listen_solo),
                leading = { MeloXSymbolIcon(MeloXSymbol.Person, Modifier.size(24.dp), MeloXSystemColors.Red) },
                trailing = {
                    MeloXGlassToggle(
                        checked = state.solo,
                        onCheckedChange = { MeloXListenTogetherCoordinator.setSolo(app, it) },
                    )
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        SettingsActionButton(stringResource(R.string.settings_listen_share)) {
            val inviter = room.users.firstOrNull()?.id ?: room.creatorId
            val url = "https://music.163.com/listen-together/share/?roomId=${room.id}&inviterId=$inviter"
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url),
                    "分享一起听邀请",
                ),
            )
        }
        Spacer(Modifier.height(10.dp))
        SettingsDangerButton(stringResource(R.string.settings_listen_end)) {
            if (!busy) {
                busy = true
                scope.launch {
                    runCatching { ops.endListenTogetherRoom(room.id) }
                        .onSuccess { MeloXListenTogetherCoordinator.clearRoom(app) }
                        .onUiFailure { message = it.message ?: "退出房间失败" }
                    busy = false
                }
            }
        }
    }
    if (busy) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
    }
    (message ?: state.lastError)?.let {
        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun StorageSettings(context: android.content.Context) {
    var usage by remember { mutableStateOf(MeloXStorageUsage()) }
    var loading by remember { mutableStateOf(true) }
    var maintenanceMessage by remember { mutableStateOf<String?>(null) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val downloads = remember(context) { MeloXDownloadStore.get(context) }
    suspend fun refresh() {
        loading = true
        usage = withContext(Dispatchers.IO) {
            val stats = StatFs(context.filesDir.path)
            MeloXStorageUsage(
                downloads = downloads.totalByteCount,
                networkCache = listOf("melox_http", "image_cache", "coil3_disk_cache")
                    .sumOf { context.cacheDir.resolve(it).treeByteCount() },
                playbackCache = context.cacheDir.resolve("melox_media").treeByteCount(),
                temporary = context.cacheDir.resolve("automix_analysis").treeByteCount(),
                localData = listOf(
                    context.filesDir.resolve("automix_analysis_index.json"),
                    context.filesDir.resolve("automix_analysis"),
                    context.filesDir.resolve("netease_library_cache"),
                ).sumOf { it.treeByteCount() },
                deviceTotal = stats.totalBytes,
                deviceAvailable = stats.availableBytes,
            )
        }
        loading = false
    }
    LaunchedEffect(Unit) { refresh() }

    var autoCache by remember { mutableStateOf(MeloXSettingsPreferences.boolean(context, "downloads_auto_cache", false)) }

    val deviceUsed = (usage.deviceTotal - usage.deviceAvailable).coerceAtLeast(0L)
    val deviceFraction = if (usage.deviceTotal > 0L) deviceUsed.toFloat() / usage.deviceTotal else 0f
    Box(Modifier.fillMaxWidth().meloXContentSurface(MeloXShapes.largeCard).padding(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            MeloXSymbolIcon(MeloXSymbol.Storage, Modifier.size(30.dp), MaterialTheme.colorScheme.onSurface)
            Text(stringResource(R.string.settings_storage_managed), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
            Text(if (loading) stringResource(R.string.settings_storage_calculating) else formatBytes(usage.managed), fontSize = 34.sp, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(
                progress = { deviceFraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            )
            Text(
                stringResource(R.string.settings_storage_device, formatBytes(deviceUsed), formatBytes(usage.deviceAvailable)),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .50f),
            )
            Text(
                stringResource(R.string.settings_storage_reclaimable, formatBytes(usage.reclaimable)),
                fontSize = 12.sp,
            )
        }
    }
    Spacer(Modifier.height(18.dp))
    Text(stringResource(R.string.settings_storage_items), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
    Spacer(Modifier.height(8.dp))
    SettingsGlassGroup {
        StorageUsageRow(MeloXSymbol.Download, stringResource(R.string.settings_storage_downloads), usage.downloads, false)
        StorageUsageRow(MeloXSymbol.Apps, stringResource(R.string.settings_storage_network), usage.networkCache, true)
        StorageUsageRow(MeloXSymbol.AutoMix, stringResource(R.string.settings_storage_playback), usage.playbackCache, true)
        StorageUsageRow(MeloXSymbol.RadioWaves, stringResource(R.string.settings_storage_temporary), usage.temporary, true)
        StorageUsageRow(MeloXSymbol.Storage, stringResource(R.string.settings_storage_local), usage.localData, true)
    }
    Spacer(Modifier.height(14.dp))
    var playbackCacheLimit by remember {
        mutableStateOf(MeloXMediaCache.limitBytes(context))
    }
    Text(stringResource(R.string.settings_storage_playback_limit), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
    Spacer(Modifier.height(8.dp))
    SettingsGlassGroup {
        listOf(256L, 512L, 1024L, 2048L).forEach { megabytes ->
            val bytes = megabytes * 1024L * 1024L
            val label = if (megabytes >= 1024L) "${megabytes / 1024L} GB" else "$megabytes MB"
            SettingsChoiceRow(label, playbackCacheLimit == bytes) {
                playbackCacheLimit = bytes
                MeloXSettingsPreferences.setLong(context, "playback_cache_limit_bytes", bytes)
                maintenanceMessage = "播放缓存上限已设为 $label，下次启动生效"
            }
        }
    }
    Text(
        stringResource(R.string.settings_storage_playback_limit_note),
        modifier = Modifier.padding(top = 6.dp),
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .50f),
    )
    Spacer(Modifier.height(18.dp))
    Text(stringResource(R.string.settings_storage_cleanup), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
    Spacer(Modifier.height(8.dp))
    SettingsGlassGroup {
        StorageActionRow(MeloXSymbol.Trash, stringResource(R.string.settings_storage_clear_all), false) { confirmation = "all_cache" }
        StorageActionRow(MeloXSymbol.Apps, stringResource(R.string.settings_storage_clear_network), true) { confirmation = "network_cache" }
        StorageActionRow(MeloXSymbol.AutoMix, stringResource(R.string.settings_storage_clear_playback), true) { confirmation = "playback_cache" }
    }
    Spacer(Modifier.height(18.dp))

    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_storage_download_lyrics), "download_lyrics", true, stringResource(R.string.settings_storage_download_lyrics_note), grouped = true)
        SettingsExternalToggleRow(stringResource(R.string.settings_storage_auto_cache), autoCache, stringResource(R.string.settings_storage_auto_cache_note), grouped = true) {
            autoCache = it
            MeloXSettingsPreferences.setBoolean(context, "downloads_auto_cache", it)
        }
    }
    if (autoCache) {
        LyricsChoiceSetting(context, stringResource(R.string.settings_storage_threshold), "downloads_auto_cache_threshold", 3, listOf(2, 3, 5, 8, 10)) { "$it 次" }
        var cacheQuality by remember { mutableStateOf(MeloXSettingsPreferences.string(context, "downloads_auto_cache_quality", MusicQuality.Standard.name)) }
        Text(stringResource(R.string.settings_storage_auto_quality), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
        Spacer(Modifier.height(8.dp))
        SettingsGlassGroup {
            MusicQuality.entries.forEach { value ->
                SettingsChoiceRow(value.title, cacheQuality == value.name) {
                    cacheQuality = value.name
                    MeloXSettingsPreferences.setString(context, "downloads_auto_cache_quality", value.name)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        SettingsActionButton(stringResource(R.string.settings_storage_reset_stats)) { downloads.resetAutomaticCacheHistory() }
    }
    Spacer(Modifier.height(10.dp))

    if (downloads.activeDownloads.isNotEmpty() || downloads.pausedDownloads.isNotEmpty()) {
        Text(stringResource(R.string.settings_storage_downloading), modifier = Modifier.padding(top=10.dp,bottom=8.dp), fontWeight=FontWeight.SemiBold)
        SettingsGlassGroup {
            downloads.activeDownloads.values.forEach { active ->
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(active.song.name, maxLines=1, overflow=TextOverflow.Ellipsis)
                        Text(active.fractionCompleted?.let { "${(it*100).toInt()}% · ${active.quality.title}" } ?: active.quality.title, color=MaterialTheme.colorScheme.onSurface.copy(alpha=.5f), fontSize=11.sp)
                    }
                    Text(stringResource(R.string.action_pause), color=MaterialTheme.colorScheme.primary, modifier=Modifier.clickable { downloads.pause(active.song.id) }.padding(8.dp))
                    Text(stringResource(R.string.action_cancel), color=MaterialTheme.colorScheme.error, modifier=Modifier.clickable { downloads.cancel(active.song.id) }.padding(8.dp))
                }
            }
            downloads.pausedDownloads.values.forEach { paused ->
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(paused.song.name, maxLines=1, overflow=TextOverflow.Ellipsis)
                        Text("${paused.fractionCompleted?.let { "${(it*100).toInt()}%" } ?: ""} · ${paused.quality.title}".trim(), color=MaterialTheme.colorScheme.onSurface.copy(alpha=.5f), fontSize=11.sp)
                    }
                    Text(stringResource(R.string.action_resume), color=MaterialTheme.colorScheme.primary, modifier=Modifier.clickable { downloads.resume(paused.song.id) }.padding(8.dp))
                    Text(stringResource(R.string.action_cancel), color=MaterialTheme.colorScheme.error, modifier=Modifier.clickable { downloads.cancel(paused.song.id) }.padding(8.dp))
                }
            }
        }
    }

    if (downloads.downloads.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        SettingsDangerButton(stringResource(R.string.settings_storage_delete_all)) { downloads.removeAll() }
    }
    downloads.errorMessage?.let { Text(it, color=MaterialTheme.colorScheme.error, fontSize=12.sp, modifier=Modifier.padding(top=10.dp)) }
    maintenanceMessage?.let { Text(it, color=MaterialTheme.colorScheme.primary, fontSize=12.sp, modifier=Modifier.padding(top=10.dp)) }
    Spacer(Modifier.height(14.dp))
    SettingsActionButton(stringResource(R.string.settings_storage_repair)) {
        downloads.repairStorage { result ->
            maintenanceMessage = result.fold(
                onSuccess = {
                    "已移除 ${it.missingRecordsRemoved} 条缺失记录、${it.orphanFilesRemoved} 个孤立文件，回收 ${formatBytes(it.recoveredBytes)}；索引已压缩。"
                },
                onFailure = { it.message ?: "修复失败" },
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsActionButton(stringResource(R.string.settings_storage_clear_temp)) {
        confirmation = "temporary"
    }
    confirmation?.let { action ->
        val (title, message) = when (action) {
            "all_cache" -> stringResource(R.string.settings_storage_confirm_all_title) to stringResource(R.string.settings_storage_confirm_all_body)
            "network_cache" -> stringResource(R.string.settings_storage_confirm_network_title) to stringResource(R.string.settings_storage_confirm_network_body)
            "playback_cache" -> stringResource(R.string.settings_storage_confirm_playback_title) to stringResource(R.string.settings_storage_confirm_playback_body)
            else -> stringResource(R.string.settings_storage_confirm_temp_title) to stringResource(R.string.settings_storage_confirm_temp_body)
        }
        MeloXGlassDialog(visible = true, onDismiss = { confirmation = null }) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(message, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f))
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) { confirmation = null }
                SettingsActionButton(stringResource(R.string.settings_storage_clear), Modifier.weight(1f)) {
                    confirmation = null
                    scope.launch {
                        val complete = withContext(Dispatchers.IO) {
                            val clearAnalysis = action == "all_cache" || action == "temporary"
                            if (action == "all_cache" || action == "network_cache") MeloXHttpClient.clearCache()
                            if (action == "all_cache" || action == "playback_cache") MeloXMediaCache.clear(context)
                            !clearAnalysis || com.lladlam.melox.core.audio.AnalysisAudioFiles.clearIdle(
                                context.cacheDir.resolve("automix_analysis")
                            )
                        }
                        maintenanceMessage = if (complete) "清理完成" else "分析文件正在使用或暂时无法删除，请稍后重试"
                        refresh()
                    }
                }
            }
        }
    }
}

private data class MeloXStorageUsage(
    val downloads: Long = 0L,
    val networkCache: Long = 0L,
    val playbackCache: Long = 0L,
    val temporary: Long = 0L,
    val localData: Long = 0L,
    val deviceTotal: Long = 0L,
    val deviceAvailable: Long = 0L,
) {
    val managed: Long get() = downloads + networkCache + playbackCache + temporary + localData
    val reclaimable: Long get() = networkCache + playbackCache + temporary
}

@Composable
private fun StorageUsageRow(symbol: MeloXSymbol, title: String, bytes: Long, showSeparator: Boolean) {
    MeloXIosListRow(
        title = title,
        detail = formatBytes(bytes),
        leading = { MeloXSymbolIcon(symbol, Modifier.size(22.dp), MeloXSystemColors.Red) },
        showTopSeparator = showSeparator,
    )
}

@Composable
private fun StorageActionRow(symbol: MeloXSymbol, title: String, showSeparator: Boolean, onClick: () -> Unit) {
    MeloXIosListRow(
        title = title,
        leading = { MeloXSymbolIcon(symbol, Modifier.size(22.dp), MeloXSystemColors.Red) },
        onClick = onClick,
        showTopSeparator = showSeparator,
    )
}

private fun java.io.File.treeByteCount(): Long = when {
    isFile -> length()
    isDirectory -> listFiles()?.sumOf { it.treeByteCount() } ?: 0L
    else -> 0L
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun SettingsOrderButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MeloXActionIcon(
            text,
            Modifier.size(18.dp),
            MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .25f),
        )
    }
}

@Composable
private fun LaunchSettings(context: android.content.Context, source: MusicSource) {
    val splitAvailable = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.splitAllowed
        ?: com.lladlam.melox.ui.layout.meloXUsesListDetail(androidx.compose.ui.platform.LocalConfiguration.current)
    val docked = MeloXSettingsRuntime.bottomTabStyle.isDock && !(splitAvailable && MeloXSettingsRuntime.splitScreenEnabled)
    val tabs = availableRootTabs(source, docked) + AppTab.Search
    val fixed = MeloXSettingsRuntime.defaultTab
    val chosen = if (MeloXSettingsRuntime.rememberLastTab) LAST_TAB else fixed
    val choices = tabs.map { it.name to it.tabLabel() } + (LAST_TAB to "上次停留的页面")
    val unavailable = AppTab.entries.firstOrNull { it.name == fixed && it !in tabs }
    MeloXSettingsDropdown(
        title = "默认进入页面",
        selected = if (choices.any { it.first == chosen } || unavailable != null) chosen else tabs.first().name,
        items = if (unavailable == null) choices else choices + (fixed to (unavailable.tabLabel() + "（暂不可用）")),
        onSelected = { MeloXSettingsPreferences.setLaunchPage(context, it) },
        grouped = true,
    )
    MeloXSettingsDropdown(
        title = "开屏停留时长",
        selected = MeloXSettingsRuntime.welcomeSeconds,
        items = listOf(0 to "就绪即进入") + (1..5).map { it to "$it 秒" },
        onSelected = { MeloXSettingsPreferences.setInt(context, WELCOME_SECONDS_KEY, it) },
        grouped = true,
    )
}

@Composable
private fun TabLayoutSettings(source: MusicSource, onOpen: (SettingsRoute) -> Unit) {
    Text("自定义页面", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
        modifier = Modifier.padding(start = 10.dp, bottom = 12.dp))
    for (route in listOf(SettingsRoute.TabHome, SettingsRoute.TabMine, SettingsRoute.TabPlayer, SettingsRoute.TabBottom)) {
        Box(Modifier.fillMaxWidth().meloXMorphOrigin(
            key = "settings_sub_${route.name}", sourceCornerRadius = 14.dp, pressScale = .985f,
        )) {
            SettingsGlassGroup {
                MeloXIosListRow(title = route.title, showTopSeparator = false, onClick = { onOpen(route) })
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    Text("启动偏好", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
        modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 12.dp))
    SettingsGlassGroup { LaunchSettings(LocalContext.current, source) }
    Text("冷启动时进入所选页面。页面暂不可用时自动回到可用首页。开屏期间可轻触跳过。",
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
}

@Composable
private fun TabPlayerSettings(context: android.content.Context) {
    SettingsToggleRow(
        context,
        "播放器按钮触感反馈",
        PLAYER_HAPTIC_FEEDBACK_KEY,
        true,
        "播放/暂停、上一首、下一首、随机与循环按钮的点击震动（省电档不触发）",
    )
}

@Composable
private fun DockTabSettings(context: android.content.Context, source: MusicSource) {
    val count = MeloXSettingsRuntime.activeDockCount
    val available = availableRootTabs(source, true).map { it.name }.toSet()
    val mine = MeloXSettingsRuntime.dockMineVisible
    val stored = MeloXSettingsRuntime.activeDockTabs
    val tabs = if (count == 0 && stored.size <= DOCK_TAB_LIMIT && mine) stored
        else availableDockTabs(stored, available, count, mine)
    fun save(order: List<String>, reset: Boolean = false) {
        val saved = if (mine || reset) order else order.toMutableList().apply {
            val old = stored.indexOf("Mine")
            add(if (old < 0 || old == stored.lastIndex) size else old.coerceAtMost(size), "Mine")
        }
        MeloXSettingsPreferences.setString(context, MeloXSettingsRuntime.bottomTabStyle.tabsKey, saved.joinToString(","))
        if (count != 0) MeloXSettingsPreferences.setInt(context, MeloXSettingsRuntime.bottomTabStyle.countKey, if (reset) 0 else order.size)
    }
    @Composable fun label(id: String) = if (id == "Mine") "我的" else AppTab.valueOf(id).tabLabel()
    Text("已选 ${tabs.size} / $DOCK_TAB_LIMIT · 长按播放栏可展开卡片", fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
    SettingsGlassGroup {
        tabs.forEachIndexed { index, name ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label(name), Modifier.weight(1f))
                SettingsOrderButton("↑", index > 0) {
                    save(tabs.toMutableList().apply { add(index - 1, removeAt(index)) })
                }
                SettingsOrderButton("↓", index < tabs.lastIndex) {
                    save(tabs.toMutableList().apply { add(index + 1, removeAt(index)) })
                }
                Text("移除", fontSize = 14.sp, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.clickable(enabled = name != "Mine" && tabs.size > 2) { save(tabs - name) }
                        .padding(10.dp).graphicsLayer { alpha = if (name != "Mine" && tabs.size > 2) 1f else .25f })
            }
        }
    }
    val shown = dockButtonSlots(availableDockTabs(tabs, available, count, mine),
        MeloXSettingsRuntime.dockMineVisible, MeloXSettingsRuntime.dockMoreVisible)
    val visibleLabels = shown.map { if (it == "More") "更多" else label(it) }
    Text("实际显示  ${visibleLabels.joinToString(" · ")}\n在「页面与标签栏 → 我的」中分别开关「我的」和「更多」。最多 6 个标签，显示「我的」时计入数量。「更多」为额外按钮，不占名额。", fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
    SettingsGlassGroup {
        (dockOptions - tabs.toSet() - "Mine").forEachIndexed { i, name ->
            val canAdd = tabs.size < DOCK_TAB_LIMIT && (count == 0 || name == "Search" || name in available)
            MeloXIosListRow(title = label(name), showTopSeparator = i > 0,
                trailing = { Text("添加", color = MaterialTheme.colorScheme.primary.copy(alpha = if (canAdd) 1f else .32f)) },
                onClick = if (canAdd) ({ save(tabs + name) }) else null)
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        MeloXIosListRow(title = "恢复当前布局默认标签", onClick = { save(MeloXSettingsRuntime.bottomTabStyle.defaults, reset = true) }, showTopSeparator = false)
    }
}

@Composable
private fun TabBottomSettings(context: android.content.Context, source: MusicSource) {
    val docked = MeloXSettingsRuntime.bottomTabStyle.isDock
    SettingsGlassGroup {
        MeloXSettingsDropdown(
            title = "播放器底部 Tab 样式",
            selected = MeloXSettingsRuntime.bottomTabStyle,
            items = BottomTabStyle.entries.map { it to it.label },
            onSelected = { MeloXSettingsPreferences.setString(context, BottomTabStyle.KEY, it.name) },
            grouped = true,
        )
        val limit = if (docked) DOCK_TAB_LIMIT else CAPSULE_TAB_LIMIT
        MeloXSettingsDropdown(
            title = if (docked) "主页标签数量（不含更多）" else "主页标签显示数量",
            selected = if (docked) MeloXSettingsRuntime.activeDockCount else MeloXSettingsRuntime.capsuleTabCount,
            items = listOf(0 to "自动") + (2..limit).map { it to "$it 个" },
            onSelected = { MeloXSettingsPreferences.setInt(context, MeloXSettingsRuntime.bottomTabStyle.countKey, it) },
            grouped = true,
        )
    }
    if (docked) {
        DockTabSettings(context, source)
        return
    }
    Text("按排序显示已开启的标签。超出数量时，最后一格为「更多」，搜索单独显示。",
        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_home), "tab_home", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_explore), "tab_explore", true, grouped = true)
        SettingsToggleRow(context, AppTab.Swipe.tabLabel(), "tab_swipe", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_library), "tab_library", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.history_title), "tab_history", true,
            if (MeloXSettingsRuntime.listeningHistoryEnabled) null else stringResource(R.string.settings_tabs_enable_first, stringResource(R.string.settings_feature_history)), grouped = true)
    }
    TabPlacements(context, SettingsRoute.TabBottom)
    var order by remember { mutableStateOf(MeloXSettingsRuntime.tabOrder) }
    SettingsGlassGroup {
        Text(stringResource(R.string.settings_tabs_order), modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
        order.forEachIndexed { index, page ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(when (page) { "Home" -> stringResource(R.string.settings_tabs_home); "Explore" -> stringResource(R.string.settings_tabs_explore); "Swipe" -> AppTab.Swipe.tabLabel(); "Library" -> stringResource(R.string.settings_tabs_library); "History" -> stringResource(R.string.history_title); "Podcasts" -> stringResource(R.string.settings_tabs_podcasts); "Downloads" -> stringResource(R.string.settings_tabs_downloads); "Cloud" -> stringResource(R.string.settings_tabs_cloud); else -> stringResource(R.string.settings_tabs_settings) }, Modifier.weight(1f))
                SettingsOrderButton("↑", index > 0) {
                    order = order.toMutableList().apply { add(index - 1, removeAt(index)) }
                    MeloXSettingsPreferences.setString(context, "tab_order", order.joinToString(","))
                }
                SettingsOrderButton("↓", index < order.lastIndex) {
                    order = order.toMutableList().apply { add(index + 1, removeAt(index)) }
                    MeloXSettingsPreferences.setString(context, "tab_order", order.joinToString(","))
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(stringResource(R.string.settings_tabs_search_note), modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .46f))
}

@Composable
private fun TabPlacements(context: android.content.Context, page: SettingsRoute) {
    listOf(
        Triple(stringResource(R.string.settings_tabs_podcasts), "podcasts", MeloXSettingsRuntime.podcastsEnabled),
        Triple(stringResource(R.string.settings_tabs_downloads), "downloads", MeloXSettingsRuntime.downloadsEnabled),
        Triple(stringResource(R.string.settings_tabs_cloud), "cloud", MeloXSettingsRuntime.cloudMusicEnabled),
    ).forEach { (title, key, enabled) ->
        Spacer(Modifier.height(10.dp))
        val (label, suffix, default) = when (page) {
            SettingsRoute.TabHome -> Triple(stringResource(R.string.settings_tabs_home_shortcut), "home", key == "podcasts")
            SettingsRoute.TabMine -> Triple(stringResource(R.string.settings_tabs_library_page), "library", true)
            else -> Triple(stringResource(R.string.settings_tabs_own_tab), "tab", false)
        }
        SettingsGlassGroup {
            SettingsToggleRow(context, "$title · $label", "placement_${key}_$suffix", default,
                if (enabled) null else stringResource(R.string.settings_tabs_enable_first, title), grouped = true)
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun TabHomeSettings(context: android.content.Context) {
    var homeOrder by remember { mutableStateOf(MeloXSettingsRuntime.homeSectionOrder) }
    SettingsGlassGroup {
        SettingsToggleRow(context, "主页跟随 QQ 音乐和网易云音乐", SERVICE_HOME_KEY, true, grouped = true)
        SettingsToggleRow(context, "节日问候与装饰", "festival_greetings", true,
            "开屏、主页和搜索栏随节日变化。开启减少动态效果后只显示静态装饰。", grouped = true)
        com.lladlam.melox.ui.discovery.WeatherGreeting(
            Modifier.padding(horizontal = 18.dp, vertical = 10.dp), showGreeting = false, inSettings = true,
        )
    }
    Spacer(Modifier.height(10.dp))
    SettingsGlassGroup {
        Text(stringResource(R.string.settings_tabs_home_sections), modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f))
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_shortcuts), "home_quick_actions", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_playlists), "home_playlists", true, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_new_songs), "home_new_songs", true, grouped = true)
        homeOrder.forEachIndexed { index, section ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(when (section) { "QuickActions" -> stringResource(R.string.settings_tabs_shortcuts); "Playlists" -> stringResource(R.string.settings_tabs_playlists); else -> stringResource(R.string.settings_tabs_new_songs) }, Modifier.weight(1f))
                SettingsOrderButton("↑", index > 0) {
                    homeOrder = homeOrder.toMutableList().apply { add(index - 1, removeAt(index)) }
                    MeloXSettingsPreferences.setString(context, "home_section_order", homeOrder.joinToString(","))
                }
                SettingsOrderButton("↓", index < homeOrder.lastIndex) {
                    homeOrder = homeOrder.toMutableList().apply { add(index + 1, removeAt(index)) }
                    MeloXSettingsPreferences.setString(context, "home_section_order", homeOrder.joinToString(","))
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    TabPlacements(context, SettingsRoute.TabHome)
}

@Composable
private fun TabMineSettings(context: android.content.Context, source: MusicSource) {
    if (MeloXSettingsRuntime.bottomTabStyle.isDock) {
        val tabs = availableRootTabs(source, true)
        val pinned = availableDockTabs(MeloXSettingsRuntime.activeDockTabs, tabs.map { it.name }.toSet(),
            MeloXSettingsRuntime.activeDockCount, MeloXSettingsRuntime.dockMineVisible)
        val slots = dockButtonSlots(pinned, MeloXSettingsRuntime.dockMineVisible, MeloXSettingsRuntime.dockMoreVisible)
        val unpinned = com.lladlam.melox.ui.player.dockDestinations(tabs, slots)
        val hidden = MeloXSettingsRuntime.dockMoreHidden
        val showMore = MeloXSettingsRuntime.dockMoreVisible
        SettingsGlassGroup {
            SettingsExternalToggleRow("底栏显示「我的」", MeloXSettingsRuntime.dockMineVisible, grouped = true) {
                MeloXSettingsPreferences.setBoolean(context, DOCK_MINE_KEY, it)
            }
            SettingsExternalToggleRow("底栏显示「更多」", showMore, grouped = true) {
                MeloXSettingsPreferences.setBoolean(context, DOCK_MORE_KEY, it)
            }
            if (showMore) {
                for (tab in unpinned) {
                    SettingsExternalToggleRow(tab.tabLabel(), tab.name !in hidden, grouped = true) { show ->
                        val next = if (show) hidden - tab.name else hidden + tab.name
                        MeloXSettingsPreferences.setString(context, DOCK_HIDDEN_KEY, next.joinToString(","))
                    }
                }
            }
        }
        Text("「我的」直达个人中心。「更多」收纳未固定的页面。隐藏更多时，底栏会保留设置入口。",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
    }
    ContentFeatureSettings(context)
    Spacer(Modifier.height(10.dp))
    var libraryPage by remember { mutableStateOf(MeloXSettingsRuntime.defaultLibraryPage) }
    SettingsGlassGroup {
        SettingsToggleRow(context, stringResource(R.string.settings_tabs_remember_library), "library_remember_page", true, grouped = true)
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_tabs_default_library),
            selected = libraryPage,
            items = listOf("Songs" to stringResource(R.string.settings_tabs_songs), "Playlists" to stringResource(R.string.settings_tabs_playlist_page), "Podcasts" to stringResource(R.string.settings_tabs_podcasts), "Cloud" to stringResource(R.string.settings_tabs_cloud), "History" to stringResource(R.string.settings_feature_history), "Downloads" to stringResource(R.string.settings_tabs_downloads))
                .filter { (value, _) ->
                    (value != "Podcasts" || MeloXSettingsRuntime.podcastsEnabled) &&
                        (value != "Podcasts" || MeloXSettingsRuntime.podcastsLibraryPlacement) &&
                        (value != "Cloud" || MeloXSettingsRuntime.cloudMusicEnabled) &&
                        (value != "Cloud" || MeloXSettingsRuntime.cloudLibraryPlacement) &&
                        (value != "History" || MeloXSettingsRuntime.listeningHistoryEnabled) &&
                        (value != "Downloads" || MeloXSettingsRuntime.downloadsEnabled) &&
                        (value != "Downloads" || MeloXSettingsRuntime.downloadsLibraryPlacement)
                },
            onSelected = { libraryPage = it; MeloXSettingsPreferences.setString(context, "library_default_page", it) },
            grouped = true,
        )
    }
    TabPlacements(context, SettingsRoute.TabMine)
}

@Composable
private fun GeneralSettings(context: android.content.Context, source: MusicSource) {
    var theme by remember { mutableStateOf(MeloXSettingsRuntime.themeMode) }
    var swipeFullAction by remember { mutableStateOf(MeloXSettingsRuntime.swipeFullAction) }
    var fontScope by remember { mutableStateOf(MeloXSettingsRuntime.systemFontScope) }
    var lyricLanguage by remember { mutableStateOf(MeloXSettingsRuntime.lyricLanguage) }
    var miSansInstalled by remember { mutableStateOf(MeloXOnDemandFont.fontFile(context) != null) }
    var miSansDownloading by remember { mutableStateOf(false) }
    var miSansError by remember { mutableStateOf<String?>(null) }
    val miSansProgress = remember { MutableStateFlow(0L) }
    val miSansProgressBytes by miSansProgress.collectAsState()
    val settingsScope = rememberCoroutineScope()

    fun startMiSansDownload() {
        if (miSansDownloading) return
        miSansDownloading = true
        miSansError = null
        miSansProgress.value = 0L
        settingsScope.launch {
            val result = MeloXOnDemandFont.ensureDownloaded(context) { done, _ ->
                miSansProgress.value = done
            }
            result.onSuccess { miSansInstalled = true }
                .onUiFailure { error -> miSansError = error.message ?: error.toString() }
            miSansDownloading = false
        }
    }
    SettingsGlassGroup {
        if (Build.VERSION.SDK_INT >= 33) {
            val localeManager = context.getSystemService(android.app.LocaleManager::class.java)
            val selectedLanguage = localeManager.applicationLocales.toLanguageTags()
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_general_language),
                selected = selectedLanguage,
                items = listOf(
                    "" to stringResource(R.string.settings_general_language_system),
                    "zh-Hans" to "简体中文",
                    "zh-Hant" to "繁體中文",
                    "en" to "English",
                    "ja" to "日本語",
                    "tr" to "Türkçe",
                ),
                onSelected = { localeManager.applicationLocales = android.os.LocaleList.forLanguageTags(it) },
                grouped = true,
            )
        } else {
            MeloXIosListRow(
                title = stringResource(R.string.settings_general_language),
                subtitle = stringResource(R.string.settings_general_language_legacy),
                onClick = { context.startActivity(Intent(AndroidSettings.ACTION_LOCALE_SETTINGS)) },
                showTopSeparator = false,
            )
        }
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_lyrics_language),
            selected = lyricLanguage,
            items = listOf(
                "system" to stringResource(R.string.settings_lyrics_language_system),
                "zh-Hans" to stringResource(R.string.settings_lyrics_language_zh_hans),
                "zh-Hant" to stringResource(R.string.settings_lyrics_language_zh_hant),
                "en" to stringResource(R.string.settings_lyrics_language_en),
                "ja" to stringResource(R.string.settings_lyrics_language_ja),
                "ko" to stringResource(R.string.settings_lyrics_language_ko),
                "tr" to stringResource(R.string.settings_lyrics_language_tr),
            ),
            onSelected = {
                lyricLanguage = it
                MeloXSettingsPreferences.setString(context, "lyric_language", it)
            },
            grouped = true,
        )
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_general_theme),
            selected = theme,
            items = listOf(
                MeloXThemeMode.System to stringResource(R.string.settings_general_theme_system),
                MeloXThemeMode.Light to stringResource(R.string.settings_general_theme_light),
                MeloXThemeMode.Dark to stringResource(R.string.settings_general_theme_dark),
            ),
            onSelected = { theme = it; MeloXSettingsPreferences.setString(context, "theme_mode", it.name) },
            grouped = true,
        )
        MeloXAccentSettings(context)
        val singlePageTablet = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.singlePageTablet
            ?: (androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600)
        if (!singlePageTablet) SettingsToggleRow(
            context,
            stringResource(R.string.settings_split_screen),
            "general_split_screen",
            true,
            stringResource(R.string.settings_split_screen_hint),
            grouped = true,
        )
        if (!singlePageTablet && MeloXSettingsRuntime.splitScreenEnabled) {
            val positions = listOf(
                MeloXSplitChromePosition.BottomLeft to stringResource(R.string.settings_position_bottom_left),
                MeloXSplitChromePosition.BottomRight to stringResource(R.string.settings_position_bottom_right),
                MeloXSplitChromePosition.Left to stringResource(R.string.settings_position_left),
                MeloXSplitChromePosition.Right to stringResource(R.string.settings_position_right),
                MeloXSplitChromePosition.TopLeft to stringResource(R.string.settings_position_top_left),
                MeloXSplitChromePosition.TopRight to stringResource(R.string.settings_position_top_right),
            )
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_split_navigation_position),
                selected = if (MeloXSettingsRuntime.autoSplitNavigation) "Auto" else MeloXSettingsRuntime.splitNavigationPosition.name,
                items = listOf("Auto" to "跟随窗口大小") + positions.map { it.first.name to it.second },
                onSelected = { MeloXSettingsPreferences.setString(context, "general_split_navigation_position", it) },
                grouped = true,
            )
            MeloXSettingsDropdown(
                title = stringResource(R.string.settings_split_mini_player_position),
                selected = MeloXSettingsRuntime.splitMiniPlayerPosition,
                items = positions,
                onSelected = { MeloXSettingsPreferences.setString(context, "general_split_mini_player_position", it.name) },
                grouped = true,
            )
        }
        LaunchSettings(context, source)
        SettingsToggleRow(context, stringResource(R.string.settings_artwork_tap_lyrics), "general_artwork_tap_lyrics", false, grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_artwork_swipe_tracks), "general_artwork_swipe_tracks", false, grouped = true)
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_general_swipe),
            selected = swipeFullAction,
            items = listOf(
                MeloXSwipeFullAction.PlayNext to stringResource(R.string.settings_general_play_next),
                MeloXSwipeFullAction.AddToQueue to stringResource(R.string.settings_general_add_queue),
            ),
            onSelected = {
                swipeFullAction = it
                MeloXSettingsPreferences.setString(context, "general_swipe_full_action", it.name)
            },
            grouped = true,
        )
        SettingsToggleRow(context, stringResource(R.string.settings_general_clipboard), "general_clipboard_links", true, stringResource(R.string.settings_general_clipboard_note), grouped = true)
        SettingsToggleRow(context, stringResource(R.string.settings_general_haptics), "general_haptic_feedback", true, grouped = true)
        MeloXSettingsDropdown(
            title = stringResource(R.string.settings_general_system_font),
            selected = fontScope,
            items = listOf(
                MeloXFontPolicy.SCOPE_MI_SANS to stringResource(R.string.settings_general_system_font_off),
                MeloXFontPolicy.SCOPE_SYSTEM_EXCEPT_LYRICS to stringResource(R.string.settings_general_system_font_non_lyrics),
                MeloXFontPolicy.SCOPE_SYSTEM to stringResource(R.string.settings_general_system_font_all),
            ),
            onSelected = {
                fontScope = it
                MeloXSettingsPreferences.setString(context, "system_font_scope", it)
                if (MeloXFontPolicy.requiresMiSans(it) && !miSansInstalled) startMiSansDownload()
            },
            grouped = true,
        )
        if (MeloXFontPolicy.requiresMiSans(fontScope)) {
            Text(
                stringResource(R.string.settings_general_system_font_note),
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .46f),
            )
            if (miSansInstalled) {
                Text(
                    stringResource(R.string.settings_general_system_font_installed),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .46f),
                )
                SettingsActionButton(stringResource(R.string.settings_general_system_font_remove)) {
                    MeloXOnDemandFont.delete(context)
                    miSansInstalled = false
                }
            } else {
                SettingsActionButton(
                    if (miSansDownloading) {
                        stringResource(R.string.settings_general_system_font_downloading)
                    } else {
                        stringResource(R.string.settings_general_system_font_download)
                    },
                ) { startMiSansDownload() }
            }
            if (miSansDownloading) {
                val percent = ((miSansProgressBytes * 100L) / MeloXOnDemandFont.DownloadBytes).coerceIn(0L, 100L)
                Text(
                    "$percent%",
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .46f),
                )
            }
            miSansError?.let { error ->
                Text(
                    error,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        SettingsToggleRow(
            context,
            stringResource(R.string.settings_general_tabbar),
            "general_disable_auto_tabbar_shrink",
            false,
            stringResource(R.string.settings_general_tabbar_note),
            grouped = true,
        )
    }
}

@Composable
fun MeloXRecognitionPanel(context: android.content.Context) {
    val client = remember(context) { SongRecognitionClient(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var duration by remember {
        mutableStateOf(MeloXSettingsPreferences.string(context, "recognition_duration", "6")
            .toIntOrNull()?.takeIf { it in listOf(0, 3, 6, 9) } ?: 6)
    }
    var offlineOnly by remember { mutableStateOf(MeloXSettingsPreferences.boolean(context, "recognition_offline")) }
    val model = remember(context) { LocalRecognitionModel(context) }
    var modelInfo by remember { mutableStateOf<LocalRecognitionModel.Progress?>(null) }
    var training by remember { mutableStateOf<Job?>(null) }
    var trainingMessage by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(model, training) {
        if (training == null) modelInfo = model.progress()
    }
    fun startTraining(clear: Boolean) {
        if (training != null) return
        confirmClear = false
        training = scope.launch {
            try {
                trainingMessage = ""
                if (clear) {
                    model.clear()
                    trainingMessage = "已清除本机识曲模型，音乐文件不受影响"
                } else {
                    val completed = model.train { info ->
                        withContext(Dispatchers.Main) { modelInfo = info }
                    }
                    modelInfo = completed
                    trainingMessage = if (completed.skipped > 0)
                        "跳过 ${completed.skipped} 首，可能因权限、音频过短或格式不支持" else "训练完成"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                trainingMessage = "训练已暂停，已完成的歌曲会保留"
                throw e
            } catch (e: Exception) {
                trainingMessage = e.message ?: "本机模型更新失败"
            } finally {
                training = null
            }
        }
    }
    fun outcome(found: List<SongRecognitionResult>): String = when {
        found.isEmpty() && offlineOnly -> "本机未匹配，请确认歌曲已训练，或换一段清晰的音乐重试"
        found.isEmpty() -> "没有识别到歌曲，请换一段清晰的音乐重试"
        found.first().song.providerTrack != null -> "本机模型匹配成功"
        else -> "在线识别完成"
    }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("靠近声源后开始识别") }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<SongRecognitionResult>>(emptyList()) }
    var recognitionJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(client) {
        onDispose {
            recognitionJob?.cancel()
            client.close()
        }
    }

    fun startCapture() {
        recognitionJob?.cancel()
        recognitionJob = scope.launch {
            working = true
            error = null
            if (duration != 0) results = emptyList()
            try {
                if (duration == 0) {
                    status = "正在持续识别；点击停止结束"
                    while (isActive) {
                        val found = client.recognize(9, offlineOnly)
                        if (found.isNotEmpty()) {
                            results = (found + results).distinctBy { it.song.id }.take(100)
                        }
                    }
                } else {
                    status = "正在聆听 ${duration} 秒…"
                    val found = client.recognize(duration, offlineOnly)
                    results = found
                    status = outcome(found)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                status = if (results.isEmpty()) "识别已停止" else "已停止，保留识别结果"
            } catch (failure: Throwable) {
                error = failure.message ?: "听歌识曲失败"
                status = "无法完成识别"
            } finally {
                working = false
            }
        }
    }

    var pendingProjection by remember { mutableStateOf(false) }
    fun startSystemCapture(resultCode: Int, data: android.content.Intent) {
        recognitionJob?.cancel()
        recognitionJob = scope.launch {
            working = true
            error = null
            results = emptyList()
            status = "正在捕获系统播放音频…"
            try {
                val found = client.recognizePlayback(resultCode, data, if (duration == 0) 9 else duration, offlineOnly)
                results = found
                status = outcome(found)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                status = "已停止"
            } catch (failure: Throwable) {
                error = failure.message ?: "系统音频识别失败"
                status = "无法完成识别"
            } finally {
                working = false
            }
        }
    }
    val projectionManager = remember(context) {
        context.getSystemService(MediaProjectionManager::class.java)
    }
    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            startSystemCapture(result.resultCode, data)
        } else {
            error = "没有获得屏幕录制授权"
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            error = "没有麦克风权限；请在系统设置中允许 Lunora 使用麦克风。"
            pendingProjection = false
        } else if (pendingProjection) {
            pendingProjection = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && projectionManager != null) {
                projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
            } else {
                error = "系统音频识别需要 Android 10 或更高版本"
            }
        } else {
            startCapture()
        }
    }

    Spacer(Modifier.height(14.dp))
    SettingsGlassGroup {
        listOf(3 to stringResource(R.string.settings_recognition_seconds_fast), 6 to stringResource(R.string.settings_recognition_seconds_recommended), 9 to stringResource(R.string.settings_recognition_seconds_noisy), 0 to "连续识别（仅麦克风）").forEach { (value, title) ->
            SettingsChoiceRow(title, duration == value) {
                if (!working) {
                    duration = value
                    MeloXSettingsPreferences.setString(context, "recognition_duration", value.toString())
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    SettingsExternalToggleRow("仅本机识别", offlineOnly) { enabled ->
        if (!working) {
            offlineOnly = enabled
            MeloXSettingsPreferences.setBoolean(context, "recognition_offline", enabled)
        }
    }
    Text(if (offlineOnly) "仅匹配下方已训练的歌曲，不发送音频指纹。"
        else "优先在本机匹配。未命中时向网易云发送音频指纹，不上传录音。",
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .66f), fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    SettingsActionButton(if (working) stringResource(R.string.settings_recognition_stop) else stringResource(R.string.settings_recognition_start)) {
        if (working) {
            recognitionJob?.cancel()
        } else if (offlineOnly && modelInfo?.trained == 0) {
            status = "请先在下方训练本机识曲模型"
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startCapture()
        } else {
            pendingProjection = false
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    Spacer(Modifier.height(8.dp))
    SettingsActionButton(if (working) "停止识别" else if (duration == 0) "系统音频识别（单次 9 秒）" else "使用系统音频识别（录屏）") {
        if (working) {
            recognitionJob?.cancel()
        } else if (offlineOnly && modelInfo?.trained == 0) {
            status = "请先在下方训练本机识曲模型"
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || projectionManager == null) {
            error = "系统音频识别需要 Android 10 或更高版本"
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
        } else {
            pendingProjection = true
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    Text(
        "使用系统音频识别时会请求录屏授权，不会保存录屏内容。",
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .46f),
        fontSize = 12.sp,
    )
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (working) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(10.dp))
        }
        Text(status, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f), fontSize = 13.sp)
    }
    error?.let { message ->
        Text(message, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
    }
    Spacer(Modifier.height(8.dp))
    SettingsGlassGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("本机识曲模型", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val info = modelInfo
            val busy = training != null
            val count = info?.trained ?: 0
            val total = info?.total ?: 0
            val note = when {
                info == null -> "正在读取本地曲库…"
                total == 0 -> "先在本地音乐中扫描歌曲，再回来训练。"
                else -> "已学习 $count / $total 首。训练读取每首歌的前 10 分钟，仅在手机保存特征。离开页面会暂停，下次可继续。"
            }
            Text(note, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f),
                modifier = Modifier.padding(vertical = 8.dp))
            if (busy && total > 0) {
                LinearProgressIndicator(
                    progress = { ((count + (info?.skipped ?: 0)).toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                Text(info?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
            }
            if (!busy && trainingMessage.isNotEmpty()) Text(trainingMessage, fontSize = 13.sp)
            if (busy || total > count) {
                SettingsActionButton(if (busy) "暂停训练" else if (count > 0) "继续训练本地曲库" else "训练本地曲库") {
                    if (busy) training?.cancel() else startTraining(clear = false)
                }
            }
            if (!busy && count > 0) {
                if (confirmClear) {
                    Text("清除后需重新训练，歌曲和收藏会保留。", fontSize = 13.sp)
                    SettingsChoiceRow("确认清除模型", false) { startTraining(clear = true) }
                    SettingsChoiceRow("取消", false) { confirmClear = false }
                } else SettingsChoiceRow("清除识曲模型", false) { confirmClear = true }
            }
        }
    }
    if (results.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.settings_recognition_results), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        SettingsGlassGroup {
            Column {
                results.forEach { result ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            PlaybackCommands.playQueue(
                                context = context,
                                songs = results.map { it.song },
                                selectedSongId = result.song.id,
                                startPositionMs = result.startTimeMs,
                            )
                        }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(result.song.artworkUrl, null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(9.dp)))
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(result.song.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(result.song.artists, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                        }
                        if (result.startTimeMs > 0L) Text("${result.startTimeMs / 1000}s", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .42f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteConfigSettings() {
    val context = LocalContext.current.applicationContext
    val status by MeloXRemoteConfigRuntime.status.collectAsState()
    val scope = rememberCoroutineScope()
    val githubRouting = remember { MeloXGitHubRouting(context) }
    val consentEnabled = MeloXRemoteConfigConsent.enabled(context)
    val source = if (!consentEnabled) {
        stringResource(R.string.settings_remote_declined)
    } else when (status.source) {
        MeloXRemoteConfigSource.BuiltIn -> stringResource(R.string.settings_remote_builtin)
        MeloXRemoteConfigSource.VerifiedRemote -> stringResource(R.string.settings_remote_verified)
        MeloXRemoteConfigSource.VersionInapplicable -> stringResource(R.string.settings_remote_inapplicable)
    }
    SettingsGlassGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(source, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.settings_remote_summary),
                modifier = Modifier.padding(top = 7.dp),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .58f),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    SettingsGlassGroup {
        RemoteConfigStatusLine(stringResource(R.string.settings_remote_version), status.config.configVersion.toString())
        RemoteConfigStatusLine(
            stringResource(R.string.settings_remote_access),
            githubRouting.effectiveRoute()?.takeIf { githubRouting.selectedSource() == MeloXGitHubSource.Auto }
                ?.let { "${it.source.label}（${it.latencyMs}ms）" }
                ?: githubRouting.selectedSource().label,
        )
        RemoteConfigStatusLine(stringResource(R.string.settings_remote_key), status.keyId ?: stringResource(R.string.settings_remote_builtin_key))
        RemoteConfigStatusLine(stringResource(R.string.settings_remote_last_check), formatRemoteConfigTime(status.lastCheckedAtEpochMs))
        RemoteConfigStatusLine(stringResource(R.string.settings_remote_last_update), formatRemoteConfigTime(status.lastUpdatedAtEpochMs))
        RemoteConfigStatusLine(
            stringResource(R.string.settings_remote_breakers),
            status.config.disabledCapabilities.takeIf(Set<String>::isNotEmpty)?.joinToString("、") ?: "无",
        )
        RemoteConfigStatusLine(stringResource(R.string.settings_remote_fallback_order), status.config.fallback.order.joinToString(" → "))
        RemoteConfigStatusLine(stringResource(R.string.settings_remote_timeout), "${status.config.fallback.timeoutMs} ms")
        RemoteConfigStatusLine("热更新", hotUpdateSummary())
    }
    status.error?.let { error ->
        Spacer(Modifier.height(12.dp))
        SettingsInfoCard("最近检查失败：$error\n已继续使用上一次有效配置或内置默认值。")
    }
    Spacer(Modifier.height(12.dp))
    SettingsActionButton(
        when {
            !consentEnabled -> stringResource(R.string.settings_remote_enable_first)
            status.refreshing -> stringResource(R.string.settings_about_checking)
            else -> stringResource(R.string.settings_remote_check)
        },
    ) {
        if (consentEnabled && !status.refreshing) {
            scope.launch { MeloXRemoteConfigRuntime.refresh(force = true) }
        }
    }
    Spacer(Modifier.height(10.dp))
    SettingsDangerButton(stringResource(R.string.settings_remote_clear)) {
        scope.launch { MeloXRemoteConfigRuntime.clearCache(context) }
    }
}

/**
 * Compact view of what the signed hot-update channel currently contributes, so
 * a maintainer can confirm a payload landed without digging through logs.
 */
@Composable
private fun hotUpdateSummary(): String {
    val text by com.lladlam.melox.core.remoteconfig.MeloXHotStrings.overrides.collectAsState()
    val colors by com.lladlam.melox.core.remoteconfig.MeloXHotStyles.colors.collectAsState()
    val scripts by com.lladlam.melox.core.remoteconfig.MeloXHotScripts.scripts.collectAsState()
    val rules by com.lladlam.melox.core.remoteconfig.MeloXHotRules.rules.collectAsState()
    val neteaseStrategy = com.lladlam.melox.core.remoteconfig.MeloXHotStrategies.value("netease_playback")
    return buildString {
        append("文案 ").append(text.values.sumOf { it.size })
        append(" · 颜色 ").append(colors.size)
        append(" · 脚本 ").append(scripts.size)
        append(" · 后缀 ").append(rules.searchTitleStripSuffixes.size)
        append(" · 网易云 ").append(neteaseStrategy)
        val overridden = text.values.sumOf { it.size } + colors.size + scripts.size +
            rules.searchTitleStripSuffixes.size
        if (overridden == 0 && neteaseStrategy == "v1") append("（未覆盖）")
    }
}

@Composable
private fun RemoteConfigStatusLine(title: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f))
        Text(value, modifier = Modifier.weight(1.4f), textAlign = TextAlign.End, fontSize = 13.sp)
    }
}

private fun formatRemoteConfigTime(value: Long): String = if (value <= 0L) {
    "尚未"
} else {
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(value))
}

@Composable
private fun AboutBrand() {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val name = stringResource(R.string.app_name)
    val wave = remember {
        androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFFFF785F), Color(0xFFF33569), Color(0xFFA02EC0))
        )
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(84.dp)) {
                val gap = 6.dp.toPx()
                val count = ((size.width / 2 - 56.dp.toPx()) / gap).toInt()
                for (i in 0 until count) {
                    val t = i.toFloat() / count
                    val amp = (3f + (1f - t) * (12f + 10f * kotlin.math.sin(i * 1.74f))).dp.toPx()
                    val dx = 56.dp.toPx() + i * gap
                    for (side in -1..1 step 2) {
                        val x = center.x + side * dx
                        drawLine(wave, androidx.compose.ui.geometry.Offset(x, center.y - amp),
                            androidx.compose.ui.geometry.Offset(x, center.y + amp),
                            strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
                            alpha = .82f - .68f * t)
                    }
                }
            }
            com.lladlam.melox.ui.theme.MeloXBrandLogo(126.dp)
        }
        Text(name, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text("Android  ·  ${BuildConfig.VERSION_NAME}", color = secondary, fontSize = 14.sp,
            modifier = Modifier.padding(top = 5.dp))
    }
    Text(stringResource(R.string.lunora_guide_intro),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, lineHeight = 25.sp)
}

@Composable
private fun AboutCredits(context: android.content.Context) {
    var credits by rememberSaveable { mutableStateOf(false) }
    MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
        MeloXIosListRow(title = stringResource(R.string.lunora_guide_credits),
            detail = stringResource(if (credits) R.string.lunora_guide_collapse else R.string.lunora_guide_expand),
            onClick = { credits = !credits }, showTopSeparator = false)
        if (credits) MeloXIosListRow(title = stringResource(R.string.lunora_guide_upstream), detail = "GitHub", onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/BobLv1018/Lunora-Android"))) }
        }, showTopSeparator = true)
    }
    androidx.compose.animation.AnimatedVisibility(visible = credits) {
        Column {
            Spacer(Modifier.height(12.dp))
            SettingsGlassGroup {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.settings_about_licenses_title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Lunora 基于 MeloX Android 修改，遵循 GNU GPLv3。\n" +
                            "qier222/YesPlayMusic：网易云接口与播放器实现参考（MIT）\n" +
                            "jayfunc/BetterLyrics：逐字歌词渲染、光效与动效参考\n" +
                            "WXRIW/Lyricify-Lyrics-Helper：QQ 匿名搜索与歌词协议、纯音乐占位识别、网易云 YRC、Lyricify Lines / Syllable 格式参考（Apache-2.0）\n" +
                            "https://github.com/WXRIW/Lyricify-Lyrics-Helper\n" +
                            "neteasecloudmusicapienhanced/api-enhanced：听歌识曲与音频指纹运行时\n" +

                             "mjhydri/BeatNet：自动混音节拍/重拍/速度分析（CC BY 4.0）\n" +
                             "NEORUAA/MeiloX：基于 Mei 的仿 Apple Music 网易云音乐客户端，提供 UI 参考\n" +
                             "lladlam/Square：Spotify 与 YouTube Music 双后端架构参考\n" +
                             "YouTube Music：基于 Square 架构，使用 vendored Metrolist InnerTube（GPL-3.0）与 NewPipeExtractor\n" +
                             "Spotify：参考 Square Spotify backend，使用 librespot-java（Apache-2.0）\n" +
                             "MakcRe/KuGouMusicApi：酷狗概念版协议、签名与每日 VIP 领取／升级接口参考（MIT）\n" +
                             "guowenye/qishui-api：汽水音乐接口、扫码登录、目录、歌词与播放字段参考（MIT）\n" +
                             "MoeKoeMusic/MoeKoeMusic：概念版桌面账号与签到流程参考（GPL-2.0）\n" +
                             "MoeKoeMusic/MoeKoeMusic-mobile：移动端签到流程与结果处理参考（GPL-2.0）；MoeKoe 项目仅作行为参考，未复制代码或界面资源\n" +
                             "lladlam/MeloX-AutoSync：本地逐字歌词对齐与发音映射参考\n" +
                             "Microsoft ONNX Runtime：本地歌词对齐推理（MIT）\n" +
                             "AndroidX / Jetpack Compose / Media3：界面、生命周期与播放基础（Apache-2.0）\n" +
                             "Jellyfin androidx-media：预编译 Media3 FFmpeg 音频解码器，受影响 Android 8.1 设备的 FLAC 软件解码回退（GPL-3.0）\n" +
                             "Coil / OkHttp / kotlinx.coroutines：封面加载、网络与协程（Apache-2.0）\n" +
                             "HarlonWang/quickjs-wrapper：LX Music 兼容音源脚本隔离运行时（各组件保留原许可证）\n" +
                             "ZXing：二维码生成（Apache-2.0）\n" +
                             "Shizuku（早期版本的兼容组件，Apache-2.0）\n" +
                             "vivo OriginOS：自动尝试原子岛通知适配，不提供单独开关\n" +
                             "thlucas1/SpotifyWebApiPython：Spotify Web API 客户端，提供 Spotify API 参考\n" +
                            "bromothymolb/bilibili-api-zoku：Bilibili API 调用整合项目，提供 Bilibili API 参考\n" +
                            "Kyant0 AndroidLiquidGlass / Backdrop：Android 液态玻璃渲染基础\n" +
                            "Qyin24 · Qyin Liquid Glass 3.0 · 液态玻璃、折射与交互（MIT）",
                        modifier = Modifier.padding(top = 10.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
            }
        }
    }
}

private val LocalSettingsGroupedRows = staticCompositionLocalOf { false }
internal val LocalSettingsGroupRowIndex = staticCompositionLocalOf { mutableIntStateOf(0) }

@Composable
private fun SettingsToggleRow(
    context: android.content.Context,
    title: String,
    key: String,
    default: Boolean,
    note: String? = null,
    grouped: Boolean = false,
    showTopSeparator: Boolean = false,
) {
    var value by remember(key) { mutableStateOf(MeloXSettingsPreferences.boolean(context, key, default)) }
    val groupRowIndex = LocalSettingsGroupRowIndex.current
    val effectiveShowTopSeparator = remember(grouped, showTopSeparator) {
        when {
            showTopSeparator -> true
            grouped -> groupRowIndex.intValue++.let { it > 0 }
            else -> false
        }
    }
    @Composable fun row() {
        MeloXIosListRow(
            title = title,
            trailing = {
                MeloXGlassToggle(checked = value, onCheckedChange = {
                    value = it
                    MeloXSettingsPreferences.setBoolean(context, key, it)
                })
            },
            showTopSeparator = effectiveShowTopSeparator,
        )
    }
    if (grouped || LocalSettingsGroupedRows.current) row() else {
        SettingsGlassGroup { row() }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SettingsExternalToggleRow(
    title: String,
    value: Boolean,
    note: String? = null,
    grouped: Boolean = false,
    onValueChange: (Boolean) -> Unit,
) {
    val groupRowIndex = LocalSettingsGroupRowIndex.current
    val effectiveShowTopSeparator = remember(grouped) { if (grouped) groupRowIndex.intValue++.let { it > 0 } else false }
    val row = @Composable {
        MeloXIosListRow(
            title = title,
            trailing = { MeloXGlassToggle(checked = value, onCheckedChange = onValueChange) },
            showTopSeparator = effectiveShowTopSeparator,
        )
    }
    if (grouped) {
        row()
    } else {
        SettingsGlassGroup { row() }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SettingsChoiceRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 16.sp)
        if (selected) Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SettingsGlassGroup(content: @Composable ColumnScope.() -> Unit) {
    val rowIndex = remember { mutableIntStateOf(0) }
    rowIndex.intValue = 0
    CompositionLocalProvider(LocalSettingsGroupRowIndex provides rowIndex) {
        MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface, content = content)
    }
}

@Composable
private fun SettingsInfoCard(value: String) {
    SettingsGlassGroup {
        Text(
            value,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .52f),
        )
    }
}

@Composable
private fun SettingsActionButton(title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(50.dp).meloXLiquidButton(
            shape = RoundedCornerShape(25.dp),
            surfaceColor = MaterialTheme.colorScheme.onBackground.copy(alpha = .06f),
        ).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(title, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun SettingsRoundButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).meloXLiquidButton(shape = CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { MeloXActionIcon(text, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun SettingsResetCard() {
    val context = LocalContext.current
    var showConfirmation by remember { mutableStateOf(false) }
    SettingsDangerButton(stringResource(R.string.settings_reset_player)) { showConfirmation = true }
    if (showConfirmation) {
        MeloXGlassDialog(visible = true, onDismiss = { showConfirmation = false }) {
            Text(stringResource(R.string.settings_reset_player_confirm_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.settings_reset_player_confirm_body), Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsActionButton(stringResource(R.string.action_cancel), Modifier.weight(1f)) { showConfirmation = false }
                SettingsActionButton(stringResource(R.string.settings_reset_player_confirm_action), Modifier.weight(1f)) {
                    // Only player/lyrics/AutoMix preferences are reset. Accounts,
                    // downloads, legal consent and saved app-wide settings stay.
                    MeloXSettingsPreferences.resetRecommendedPlayerSettings(context)
                    MeloXPlaybackModePreferences.reset(context)
                    PlaybackCommands.changeQuality(context, MusicQuality.Standard)
                    showConfirmation = false
                }
            }
        }
    }
}

@Composable
private fun SettingsDangerButton(title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(54.dp).meloXLiquidButton(
            shape = RoundedCornerShape(27.dp),
            tint = MaterialTheme.colorScheme.error.copy(alpha = .25f),
            surfaceColor = MaterialTheme.colorScheme.error.copy(alpha = .20f),
        ).clickable(onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(title, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold) }
}
