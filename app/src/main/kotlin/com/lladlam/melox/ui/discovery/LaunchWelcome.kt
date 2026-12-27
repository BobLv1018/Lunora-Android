package com.lladlam.melox.ui.discovery

import android.content.Context
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.lladlam.melox.ui.layout.WindowPresentation
import com.lladlam.melox.ui.layout.launchPresentation
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.dailyhistory.accountKeyOf
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.music.provider.ProviderAccountManager
import com.lladlam.melox.core.music.provider.UserLibraryCapability
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSymbolVariant
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.theme.meloXAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.sin
import java.time.LocalDateTime
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

internal data class WelcomeProfile(val name: String, val avatar: String?, val membership: String? = null)
private val guest = WelcomeProfile("默认用户", null)

@Composable
internal fun currentGreeting(): DailyGreeting {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clock by produceState(remember { LocalDateTime.now() }, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = LocalDateTime.now()
                delay(60_000L - (System.currentTimeMillis() % 60_000L))
            }
        }
    }
    val greeting = remember(clock) { dailyGreeting(clock) }
    if (!com.lladlam.melox.ui.settings.MeloXSettingsRuntime.festivalEnabled) return greeting
    val date = clock.toLocalDate()
    val event = remember(date) { festivalOn(date) }
    return if (event == null) greeting else greeting.copy(salutation = event.title, festival = event)
}

@Composable
internal fun HomeGreeting(modifier: Modifier = Modifier) {
    val day = currentGreeting()
    val ink = MaterialTheme.colorScheme.onBackground
    Column(modifier.festivalTrim(day.festival).padding(top = if (day.festival == null) 0.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(day.salutation, color = ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
        Text(day.verse.text, color = ink.copy(alpha = .78f), fontSize = 15.sp, lineHeight = 22.sp)
        Text(day.verse.credit, color = ink.copy(alpha = .55f), fontSize = 12.sp)
    }
}

private data class Owner(val source: MusicSource, val key: String?)

private fun saveProfile(context: Context, owner: Owner, profile: WelcomeProfile) {
    if (owner.key == null) return
    context.getSharedPreferences("launch_profile", Context.MODE_PRIVATE).edit()
        .putString("owner", owner.key).putString("name", profile.name)
        .putString("avatar", profile.avatar)
        .putString("membership", profile.membership)
        .putLong("membership_saved", System.currentTimeMillis()).apply()
}

// A successful home refresh supersedes the previous launch snapshot. Verify the
// ID as well as the platform so an old response can't populate a new account.
@Composable
internal fun SyncWelcomeProfile(source: MusicSource, account: HomeAccountUi?) {
    val state = LocalWelcomeAvatar.current ?: return
    val context = LocalContext.current.applicationContext
    LaunchedEffect(source, account, state.ownerKey) {
        if (account == null || account.name.isBlank() || account.accountId.isBlank()) {
            return@LaunchedEffect
        }
        val key = accountKeyOf(source.storageValue + "/" + account.accountId)
        val live = WelcomeProfile(account.name, account.avatarUrl?.takeIf { it.isNotBlank() }, account.membership)
        val accepted = try {
            withContext(Dispatchers.IO) {
                val owner = currentOwner(context) ?: return@withContext false
                if (owner.source != source || owner.key != key) {
                    return@withContext false
                }
                true
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            false
        }
        if (accepted) {
            state.source = source
            // An incomplete service response must not wipe a verified cached portrait.
            val previous = state.profile.takeIf { state.ownerKey == key }
            state.ownerKey = key
            if (source == MusicSource.QQMusic && live.avatar == null && previous?.avatar != null &&
                live.name == "QQ音乐用户 ${account.accountId}") return@LaunchedEffect
            val updated = live.copy(avatar = live.avatar ?: previous?.avatar)
            state.profile = updated
            withContext(Dispatchers.IO) { saveProfile(context, Owner(source, key), updated) }
        }
    }
}

private fun currentOwner(context: Context): Owner? {
    val manager = ProviderAccountManager(context)
    val preferred = MusicProviderSelectionStore.selectedSource(context)
    val sources = listOf(preferred) + MusicProviderSelectionStore.visibleSources()
    for (source in sources.distinct()) {
        if (source == MusicSource.Local) continue
        val session = manager.state(source)
        if (!session.loggedIn) continue
        val id = if (source == MusicSource.Netease) NeteaseSessionStore.historyOwner(context)?.first
            else session.accountId
        // Some providers restore a valid session before they have an account ID.
        // They are authenticated, but cannot safely use a persisted profile yet.
        return Owner(source, id?.takeIf { it.isNotBlank() }?.let { accountKeyOf(source.storageValue + "/" + it) })
    }
    return null
}

private suspend fun fetchProfile(context: Context, owner: Owner): WelcomeProfile? {
    val profile = if (owner.source == MusicSource.Netease) {
        val data = NeteaseSearchClient().accountProfile(NeteaseSessionStore.readCookie(context))
        WelcomeProfile(data.nickname, data.avatarUrl, if (data.vipType > 0) "网易云 VIP" else null)
    } else {
        val provider = MeloXMusicProviders.create(context).require(owner.source) as? UserLibraryCapability
        val data = provider?.accountSummary() ?: return null
        WelcomeProfile(data.displayName, data.avatarUrl, data.membership)
    }
    return profile.takeIf { it.name.isNotBlank() && !it.name.equals("null", true) }
}

@Stable
internal class WelcomeAvatarState(visible: Boolean) {
    val preparation = LaunchPreparation()
    var visible by mutableStateOf(visible)
    var profile by mutableStateOf<WelcomeProfile?>(null)
    var source by mutableStateOf<MusicSource?>(null)
    var ownerKey by mutableStateOf<String?>(null)
    var revision by mutableIntStateOf(0)
    var destination by mutableStateOf<Rect?>(null)
    var menuDestination by mutableStateOf<Rect?>(null)
    var settingsOrigin by mutableStateOf<Rect?>(null)
}

internal val LocalWelcomeAvatar = staticCompositionLocalOf<WelcomeAvatarState?> { null }

// The home header and the flying avatar use the same crop and missing-image treatment.
@Composable
internal fun WelcomeAvatar(profile: WelcomeProfile?, large: Boolean, onImageSettled: (String) -> Unit = {}) {
    val accent = meloXAccent()
    Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.surface)
        .background(accent.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
        val icon = if (profile == guest) MeloXSymbol.Person else MeloXSymbol.MusicNote
        MeloXSymbolIcon(icon, Modifier.fillMaxSize(.60f), accent, MeloXSymbolVariant.Fill,
            iconSize = if (large) 60.sp else 24.sp)
        val url = profile?.avatar
        if (!url.isNullOrBlank()) AsyncImage(
            model = url, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onSuccess = { onImageSettled(url) }, onError = { onImageSettled(url) },
        )
    }
}

private suspend fun readOwner(context: Context): Owner? = withContext(Dispatchers.IO) {
    // Allow the session stores to finish restoration before confirming a guest.
    currentOwner(context) ?: run {
        delay(240)
        currentOwner(context)
    }
}

private suspend fun WelcomeAvatarState.loadProfile(context: Context) {
    val owner = readOwner(context)
    if (owner == null) {
        source = null
        ownerKey = null
        profile = guest
        return
    }
    if (owner.key == null || ownerKey != owner.key) profile = null
    source = owner.source
    ownerKey = owner.key
    val cached = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("launch_profile", Context.MODE_PRIVATE)
        if (owner.key == null || prefs.getString("owner", null) != owner.key) null else
            prefs.getString("name", null)?.takeIf { it.isNotBlank() }
                ?.let { WelcomeProfile(it, prefs.getString("avatar", null),
                    prefs.getString("membership", null)?.takeIf {
                        System.currentTimeMillis() - prefs.getLong("membership_saved", 0L) in 0L..120_000L
                    }) }
    }
    if (profile == null) profile = cached
    if (profile != null || !MeloXSettingsPreferences.boolean(context, "onboarding_completed", false)) return
    val fresh = withContext(Dispatchers.IO) {
        val data = fetchProfile(context, owner)
        if (currentOwner(context) != owner) return@withContext null
        data
    }
    if (profile == null && fresh != null && ownerKey == owner.key && source == owner.source) {
        profile = fresh
        withContext(Dispatchers.IO) { saveProfile(context, owner, fresh) }
    }
}

@Composable
internal fun WelcomeHost(enabled: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val presentation = launchPresentation()
    val tv = presentation == WindowPresentation.Television
    val first = remember { !MeloXSettingsPreferences.boolean(context, "onboarding_completed", false) }
    val duration = remember { MeloXSettingsRuntime.welcomeSeconds }
    var intro by remember { mutableStateOf(enabled && (first || tv) && duration > 0) }
    val state = remember { WelcomeAvatarState(enabled && !first && !tv && duration > 0) }
    val showIntro = enabled && intro
    val selection by MusicProviderSelectionStore.changes.collectAsState()
    val qqRevision by QQMusicSessionStore.accountRevision.collectAsState()
    LaunchedEffect(selection, qqRevision, state.revision) {
        try {
            state.loadProfile(context)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // A failed read is not evidence of logout. Retry without displaying a guest.
            delay(350)
            try {
                state.loadProfile(context)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Keep the neutral greeting until the home refresh supplies a verified account.
            }
        }
    }
    LaunchedEffect(enabled) { if (!enabled) state.visible = false }
    // Keep the same foreground device sessions through the splash handoff.
    // Their I/O never gates the first frame or the welcome progress bar.
    val headsets = com.lladlam.melox.ui.player.headset.rememberConnectedHeadsets()
    CompositionLocalProvider(
        LocalWelcomeAvatar provides state,
        com.lladlam.melox.ui.player.headset.LocalHeadsets provides headsets,
    ) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            if (!showIntro) false else when (key.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (key.action == KeyEvent.ACTION_UP) intro = false
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        }) {
            content()
            if (showIntro) {
                DeviceIntro(presentation, if (first) minOf(2, duration) else duration) { intro = false }
            } else if (state.visible && enabled) {
                LaunchUiWarmup()
                WelcomeOverlay(state)
            }
        }
    }
}

@Composable
private fun WelcomeOverlay(state: WelcomeAvatarState) {
    val appear = remember { Animatable(0f) }
    val flight = remember { mutableFloatStateOf(0f) }
    val reduce = MeloXSettingsRuntime.reduceMotion
    val accent = meloXAccent()
    val canvas = MaterialTheme.colorScheme.background
    var root by remember { mutableStateOf(Offset.Zero) }
    var landing by remember { mutableStateOf<Rect?>(null) }
    var intoMenu by remember { mutableStateOf(false) }
    var settledUrl by remember { mutableStateOf<String?>(null) }
    var skip by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val seconds = remember { MeloXSettingsRuntime.welcomeSeconds }
    var remaining by remember { mutableIntStateOf(seconds) }
    var coverLabelShown by remember { mutableStateOf(false) }
    val status = state.progress(settledUrl, coverLabelShown)
    // Cached images may complete before any other task. Give their stage a visible frame
    // and reading time within the original launch deadline, even on a memory cache hit.
    LaunchedEffect(status.coverStage) {
        coverLabelShown = false
        if (status.coverStage) {
            withFrameNanos { }
            delay(450L)
            coverLabelShown = true
        }
    }
    var settledAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(status.settled) {
        settledAt = if (status.settled) android.os.SystemClock.uptimeMillis() else 0L
    }
    var highWater by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(status.fraction) { highWater = maxOf(highWater, status.fraction.coerceAtMost(.98f)) }
    val displayed by androidx.compose.animation.core.animateFloatAsState(
        if (status.fraction >= 1f) 1f else highWater,
        tween(if (reduce) 0 else if (leaving) 150 else 360), label = "launch tasks",
    )
    LaunchedEffect(Unit) {
        val started = android.os.SystemClock.uptimeMillis()
        appear.animateTo(1f, tween(if (reduce) 0 else 220))
        fun elapsed() = android.os.SystemClock.uptimeMillis() - started
        // Reading time overlaps data loading. Slow networks cannot extend the deadline.
        while (!skip) {
            val left = welcomeWaitMillis(elapsed(), ready = true, seconds = seconds)
            remaining = ((left + 999L) / 1_000L).toInt()
            if (left == 0L) break
            withTimeoutOrNull((left - 1L) % 1_000L + 1L) {
                snapshotFlow { skip }.first { it }
            }
        }
        if (!skip && seconds > 0) {
            withTimeoutOrNull(welcomeWaitMillis(elapsed(), ready = false, seconds = seconds)) {
                while (!skip) {
                    snapshotFlow { skip || settledAt > 0L }.first { it }
                    val since = settledAt
                    val left = 480L - (android.os.SystemClock.uptimeMillis() - since)
                    if (skip || left <= 0L) break
                    withTimeoutOrNull(left) { snapshotFlow { skip || settledAt != since }.first { it } }
                    if (since == settledAt) break
                }
            }
        }
        leaving = true
        withFrameNanos { }
        if (!reduce && !skip && state.destination == null && state.menuDestination == null) {
            withTimeoutOrNull(480L) {
                snapshotFlow { state.menuDestination ?: state.destination }
                    .first { it != null && !it.isEmpty }
            }
        }
        intoMenu = !reduce && state.menuDestination != null
        landing = (state.menuDestination ?: state.destination)?.takeIf { !reduce && it.width > 0f && it.height > 0f }
        val duration = when {
            reduce -> 0L
            landing == null -> 200L
            intoMenu -> 670L
            else -> 540L
        }
        val easing = if (intoMenu) CubicBezierEasing(.37f, .04f, .37f, 1f) else CubicBezierEasing(.32f, .04f, .16f, 1f)
        if (duration > 0L) {
            // Bound the visual step after a stalled frame, but never trap a slow device on launch.
            val start = withFrameNanos { it }
            var previous = start
            var elapsedNs = 0L
            while (elapsedNs < duration * 1_000_000L) {
                val now = withFrameNanos { it }
                if (now - start > 1_600_000_000L) break
                elapsedNs += (now - previous).coerceIn(0L, 48_000_000L)
                previous = now
                val target = if (intoMenu) state.menuDestination else state.destination
                if (landing != null && target != null && !target.isEmpty) landing = target
                flight.floatValue = easing.transform((elapsedNs / (duration * 1_000_000f)).coerceAtMost(1f))
            }
            flight.floatValue = 1f
            withFrameNanos { }
        }
        state.visible = false
    }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { root = it.boundsInWindow().topLeft }
        .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "跳过开屏") { skip = true }) {
        val side = minOf(108.dp, maxHeight * .24f, maxWidth * .33f)
        val top = maxHeight * if (maxHeight < 500.dp) .08f else .17f
        val origin = with(LocalDensity.current) { Offset(maxWidth.toPx() / 2f, (top + side / 2f).toPx()) }
        val glow = remember(canvas, accent, origin) {
            Brush.radialGradient(listOf(accent.copy(alpha = .10f), canvas), center = origin,
                radius = maxOf(origin.x, origin.y, 1f) * 1.55f)
        }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - flight.value }
            .background(canvas).background(glow))
        Box(Modifier.align(Alignment.TopCenter).offset(y = top).size(side).graphicsLayer {
            val t = flight.value
            val target = landing
            val sideRatio = (target?.width ?: size.width) / size.width.coerceAtLeast(1f)
            val pull = if (intoMenu) ((t - .61f) / .39f).coerceIn(0f, 1f) else 0f
            val stretch = sin(Math.PI * pull).toFloat()
            val scale = (1f + (sideRatio - 1f) * t) * (.90f + .10f * appear.value)
            scaleX = scale * (1f - .94f * pull) * (1f + .50f * stretch)
            scaleY = scale * (1f - .94f * pull) * (1f - .27f * stretch)
            alpha = appear.value * if (target == null) 1f - t else (1f - pull * pull * pull)
            if (target != null) {
                val delta = target.center - root - origin
                translationX = delta.x * t
                translationY = delta.y * t - (if (intoMenu) 39.dp else 28.dp).toPx() * sin(Math.PI * t).toFloat()
            }
        }) {
            WelcomeAvatar(state.profile, large = true) { settledUrl = it }
            if (intoMenu) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val p = ((flight.value - .52f) / .48f).coerceIn(0f, 1f)
                val shine = sin(Math.PI * p).toFloat()
                drawCircle(Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = .74f * shine),
                    androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.White.copy(alpha = .55f * shine))),
                    radius = size.minDimension * .48f, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
            }
        }
        val name = state.profile?.name
        val day = currentGreeting()
        val showVerse = maxHeight - top - side > 300.dp && maxWidth >= 300.dp
        val progressGap = if (maxHeight > 550.dp) 42.dp else 16.dp
        val roomForGreeting = maxHeight > 610.dp
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = top + side + 22.dp)
                .padding(horizontal = 28.dp).graphicsLayer {
                    alpha = appear.value * (1f - 2.5f * flight.value).coerceAtLeast(0f)
                    translationY = 12.dp.toPx() * (1f - appear.value - flight.value)
                },
        ) {
            val ink = MaterialTheme.colorScheme.onBackground
            val greeting = remember { launchGreeting(LocalDateTime.now().hour, false) }
            Text(if (name.isNullOrBlank() || state.profile == guest) day.festival?.title ?: greeting else "${day.salutation}，$name",
                color = ink, fontWeight = FontWeight.SemiBold,
                fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showVerse) {
                if (!name.isNullOrBlank() && state.profile != guest && roomForGreeting) {
                    Text(greeting.substringAfter("，"), color = accent, fontSize = 15.sp,
                        modifier = Modifier.padding(top = 8.dp), maxLines = 1)
                }
                Spacer(Modifier.height(22.dp))
                Text(day.verse.text, fontSize = 15.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = ink.copy(alpha = .76f))
                Spacer(Modifier.height(7.dp))
                Text(day.verse.credit, fontSize = 13.sp, color = ink.copy(alpha = .56f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(progressGap))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { displayed },
                modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(.84f).height(6.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape),
                color = accent, trackColor = accent.copy(alpha = .15f),
                strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(12.dp))
            Text(when {
                leaving && status.fraction < 1f -> "正在进入，剩余内容稍后加载"
                status.settled && remaining > 0 -> "${status.label} · $remaining 秒后进入"
                else -> status.label
            },
                fontSize = 13.sp, color = ink.copy(alpha = .66f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (showVerse) {
                Spacer(Modifier.height(6.dp))
                Text(status.summary.ifBlank { "正在准备启动资源" }, fontSize = 12.sp,
                    color = ink.copy(alpha = .64f), maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (!leaving && seconds > 0) Text("轻触跳过", fontSize = 12.sp, color = ink.copy(alpha = .56f))
            }

        }
    }
}
