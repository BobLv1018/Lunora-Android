package com.lladlam.melox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lladlam.melox.R
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.theme.MeloXBrandLogo
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.legal.*

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.drawscope.clipPath
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

internal enum class SetupStep { Welcome, Appearance, Account, Ready, Legal, Cloud }

@Composable
internal fun <T> SetupTransition(step: T, content: @Composable (T) -> Unit) {
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else 450
    val touch = remember { floatArrayOf(0.5f, 0.88f) }
    AnimatedContent(
        targetState = step,
        modifier = Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val down = event.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                    touch[0] = down.position.x / size.width.coerceAtLeast(1)
                    touch[1] = down.position.y / size.height.coerceAtLeast(1)
                }
            }
        },
        transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
        label = "Setup navigation",
    ) { page ->
        val origin = remember(page) { touch.copyOf() }
        val path = remember { Path() }
        val progress = transition.animateFloat({ tween(duration) }, label = "Setup reveal") {
            when (it) {
                EnterExitState.PreEnter -> 0f
                EnterExitState.Visible -> 1f
                EnterExitState.PostExit -> 2f
            }
        }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(progress) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (progress.value != 1f) event.changes.forEach { it.consume() }
                        }
                    }
                }
                .drawWithContent {
                    val remaining = (1f - progress.value).coerceIn(0f, 1f)
                    if (remaining == 0f) {
                        drawContent()
                    } else {
                        val x = size.width * origin[0]
                        val y = size.height * origin[1]
                        val radius = 28.dp.toPx() * remaining
                        path.reset()
                        path.addRoundRect(RoundRect(
                            (x - radius * 2) * remaining, (y - radius) * remaining,
                            size.width + (x + radius * 2 - size.width) * remaining,
                            size.height + (y + radius - size.height) * remaining,
                            radius, radius,
                        ))
                        clipPath(path) { this@drawWithContent.drawContent() }
                    }
                }
                .background(MaterialTheme.colorScheme.background)
                .graphicsLayer {
                    val p = progress.value
                    scaleX = 1f - 0.055f * kotlin.math.abs(1f - p)
                    scaleY = scaleX
                    alpha = (p * 6f).coerceIn(0f, 1f)
                },
        ) { content(page) }
    }
}

@Composable
private fun setupBackground(): Brush = Brush.verticalGradient(
    listOf(
        MaterialTheme.colorScheme.primary.copy(alpha = .12f),
        MaterialTheme.colorScheme.background,
        MaterialTheme.colorScheme.background,
    ),
)

@Composable
internal fun MeloXOnboardingWelcomePage(
    onContinue: () -> Unit,
    onLicenses: () -> Unit,
    onImported: () -> Unit,
) {
    val restore = com.lladlam.melox.ui.settings.rememberSettingsImport(onImported)
    SetupSurface(SetupStep.Welcome, "欢迎使用 Lunora", stringResource(R.string.onboarding_continue),
        stringResource(R.string.onboarding_licenses), onContinue, onLicenses) {
        Text(stringResource(R.string.onboarding_welcome_subtitle),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .78f), fontSize = 17.sp,
            textAlign = TextAlign.Center, lineHeight = 25.sp)
        Spacer(Modifier.height(12.dp))
        MeloXGlassButton(
            onClick = restore,
            modifier = Modifier.heightIn(min = 48.dp),
            style = MeloXGlassButtonStyle.Plain,
        ) {
            Text("导入配置", color = com.lladlam.melox.ui.theme.meloXAccent(), fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.onboarding_disclaimer),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .60f), fontSize = 13.sp,
            textAlign = TextAlign.Center, lineHeight = 20.sp)
    }
}

@Composable
internal fun MeloXOnboardingChoicePage(
    title: String,
    primaryLabel: String,
    secondaryLabel: String?,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
    step: SetupStep,
    primaryModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler { }
    SetupSurface(step, title, primaryLabel, secondaryLabel, onPrimary, onSecondary, primaryModifier, content)
}

@Composable
internal fun MeloXOnboardingLegalPage(onAgree: () -> Unit, onDecline: () -> Unit, onOpenProject: () -> Unit) {
    MeloXOnboardingChoicePage(
        step = SetupStep.Legal, title = "隐私与使用须知",
        primaryLabel = stringResource(R.string.legal_agree_continue),
        secondaryLabel = stringResource(R.string.legal_decline_exit),
        onPrimary = onAgree, onSecondary = onDecline,
    ) {
        Text(stringResource(R.string.legal_welcome_body), fontSize = 15.sp, lineHeight = 22.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .78f), textAlign = TextAlign.Start)
        MeloXLegalLinks(modifier = Modifier.padding(vertical = 16.dp))
        Text(stringResource(R.string.legal_agree_note), fontSize = 12.sp, lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .54f), textAlign = TextAlign.Center)
        MeloXGlassButton(onClick = onOpenProject, style = MeloXGlassButtonStyle.Plain) {
            Text(stringResource(R.string.legal_project))
        }
    }
}

@Composable
internal fun MeloXOnboardingCloudPage(onReject: () -> Unit, onAccept: () -> Unit) {
    var showPolicy by remember { mutableStateOf(false) }
    MeloXOnboardingChoicePage(
        step = SetupStep.Cloud, title = "云控选择", primaryLabel = "同意并启用", secondaryLabel = "暂不启用",
        onPrimary = onAccept, onSecondary = onReject,
    ) {
        Text("云控用于更新音乐源及相关功能的兼容配置。启用后，应用每次进入前台时会检查一次带签名的配置，之后每两小时检查一次。\n\n选择「同意并启用」表示你同意云控隐私协议。暂不启用不影响其他独立功能。之后可在设置中更改。", fontSize = 15.sp, lineHeight = 23.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f))
        MeloXGlassButton(onClick = { showPolicy = true }, style = MeloXGlassButtonStyle.Plain) {
            Text("查看云控隐私协议")
        }
    }
    if (showPolicy) MeloXLegalDocumentDialog(MeloXLegalDocument.CloudControlPrivacy, onDismiss = { showPolicy = false })
}

/** 首启外观选择页（澜音 fork：组合进 onboardingPage = 0，顺序为欢迎页 → 外观 → 账号页）。 */
@Composable
internal fun MeloXOnboardingAppearancePage(
    onLanyin: () -> Unit,
    onAppleMusic: () -> Unit,
) {
    MeloXOnboardingChoicePage(
        step = SetupStep.Appearance, title = "选择你的外观",
        primaryLabel = "使用 Lunora 外观",
        secondaryLabel = "使用 Apple Music 外观",
        onPrimary = onLanyin,
        onSecondary = onAppleMusic,
    ) {
        Text("点按预览即可选择，之后可在「设置 › 外观」中更改。",
            Modifier.fillMaxWidth(), fontSize = 14.sp, lineHeight = 21.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .72f))
        Row(
            Modifier.fillMaxWidth().padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppearanceChoiceCard(
                label = "Lunora",
                modifier = Modifier.weight(1f),
                onClick = onLanyin,
            ) { MeloXHomePreview() }
            AppearanceChoiceCard(
                label = "Apple Music",
                modifier = Modifier.weight(1f),
                onClick = onAppleMusic,
            ) { AppleMusicHomePreview() }
        }
    }
}

@Composable
internal fun MeloXOnboardingAccountPage(
    isLoggedIn: Boolean,
    nickname: String?,
    avatarUrl: String?,
    onLogin: () -> Unit,
    onFinish: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).background(setupBackground()).safeDrawingPadding(),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (isLoggedIn) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(96.dp).clip(CircleShape),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    nickname.orEmpty().ifBlank { stringResource(R.string.onboarding_account_title) },
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.onboarding_account_logged_in),
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                MeloXBrandLogo(88.dp)
                Spacer(Modifier.height(18.dp))
                Text(
                    stringResource(R.string.onboarding_account_title),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.onboarding_account_body),
                    modifier = Modifier.padding(top = 10.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                )
                Column(
                    Modifier.fillMaxWidth().padding(top = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    listOf(
                        R.string.onboarding_benefit_sync,
                        R.string.onboarding_benefit_recommend,
                        R.string.onboarding_benefit_local,
                    ).forEach { benefit ->
                        Text(
                            "• ${stringResource(benefit)}",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .74f),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
        ) {
            if (isLoggedIn) {
                MeloXGlassButton(
                    onClick = onFinish,
                    modifier = Modifier.fillMaxWidth(),
                    style = MeloXGlassButtonStyle.BorderedProminent,
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Text(stringResource(R.string.onboarding_start), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                MeloXGlassButton(
                    onClick = onLogin,
                    modifier = Modifier.fillMaxWidth(),
                    style = MeloXGlassButtonStyle.BorderedProminent,
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Text(stringResource(R.string.app_login_netease), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                MeloXGlassButton(
                    onClick = onFinish,
                    modifier = Modifier.fillMaxWidth(),
                    style = MeloXGlassButtonStyle.Plain,
                    contentPadding = PaddingValues(vertical = 9.dp),
                ) {
                    Text(stringResource(R.string.onboarding_maybe_later), fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
internal fun MeloXAppearancePickerPage(
    onSelectMeloX: () -> Unit,
    onSelectAppleMusic: () -> Unit,
) = MeloXOnboardingAppearancePage(onSelectMeloX, onSelectAppleMusic)

@Composable
private fun AppearanceChoiceCard(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 310.dp)
                .aspectRatio(0.62f)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                .background(Color.Black)
                .border(0.75.dp, Color.White.copy(alpha = .14f), androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                .clickable(onClick = onClick),
        ) { content() }
        Text(
            label,
            modifier = Modifier.padding(top = 10.dp),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MeloXHomePreview() {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("首页", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("下午好", color = Color.White.copy(alpha = .45f), fontSize = 11.sp, modifier = Modifier.padding(top = 14.dp))
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PreviewTile("每日推荐", listOf(Color(0xFFFF4D7D), Color(0xFFFF7A5C)), Modifier.weight(1f))
            PreviewTile("热歌榜", listOf(Color(0xFFFFA23D), Color(0xFFFF7A3D)), Modifier.weight(1f))
        }
        Text("推荐歌单", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.padding(top = 8.dp).weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PreviewSleeve("日落", Modifier.weight(1f).fillMaxSize())
            PreviewSleeve("远山", Modifier.weight(1f).fillMaxSize())
        }
    }
}

@Composable
private fun PreviewTile(title: String, colors: List<Color>, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(64.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(colors)),
        contentAlignment = Alignment.BottomStart,
    ) {
        Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(7.dp))
    }
}

@Composable
private fun PreviewSleeve(seed: String, modifier: Modifier) {
    androidx.compose.foundation.Image(
        painter = remember(seed) { com.lladlam.melox.ui.artwork.MoonlitCover(seed) },
        contentDescription = null,
        modifier = modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
    )
}

@Composable
private fun AppleMusicHomePreview() {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("主页", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("为你推荐", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Text("来自网易云音乐", color = Color.White.copy(alpha = .68f), fontSize = 9.sp)
        Column(Modifier.padding(top = 6.dp).weight(1f).fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(Color(0xff30243e)), horizontalAlignment = Alignment.CenterHorizontally) {
            PreviewSleeve("潮汐", Modifier.fillMaxWidth().weight(1f))
            Text("潮汐", Modifier.padding(vertical = 4.dp), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color.White)
        }
    }
}
