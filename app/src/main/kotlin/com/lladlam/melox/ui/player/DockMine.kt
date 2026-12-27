package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.account.NeteaseAccountProfile
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.discovery.LocalWelcomeAvatar
import com.lladlam.melox.ui.discovery.WelcomeAvatar
import com.lladlam.melox.ui.discovery.WelcomeProfile
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.provider.MeloXProviderServicesActivity
import com.lladlam.melox.ui.provider.MusicServiceIcon

// Reuse the launcher identity and the session-scoped badge shared with the settings page.
@Composable
internal fun DockMineContent(
    ink: Color, netease: NeteaseAccountProfile?,
) {
    val context = LocalContext.current
    val welcome = LocalWelcomeAvatar.current
    val source = welcome?.source ?: MusicSource.Netease.takeIf { netease != null }
    val account = netease?.takeIf { source == MusicSource.Netease }
    val profile = account?.let { WelcomeProfile(it.nickname, it.avatarUrl) } ?: welcome?.profile
    val loading = welcome != null && profile == null && source == null
    val name = profile?.name?.takeIf { source != null && it.isNotBlank() }
        ?: source?.displayName ?: if (loading) "正在读取账户" else "默认用户"
    val shape = RoundedCornerShape(16.dp)
    val wash = ink.copy(alpha = .065f)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth()
            .clip(shape).background(wash).clickable {
                MeloXProviderServicesActivity.launch(context)
            }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp)) { WelcomeAvatar(profile, large = false) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val membership = source?.let {
                    val fallback = if (account != null) "网易云 VIP".takeIf { account.vipType > 0 } else profile?.membership
                    com.lladlam.melox.ui.account.serviceMembership(it, fallback = fallback)
                }
                membership?.let { com.lladlam.melox.ui.account.MembershipBadge(it) }
                Text(name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (source != null) MusicServiceIcon(source, Modifier.size(16.dp))
                    Text(when {
                        source != null -> if (name == source.displayName) "已登录" else source.displayName + " · 已登录"
                        loading -> "音乐服务"
                        else -> "登录音乐账号"
                    }, color = ink.copy(alpha = .72f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                account?.signature?.takeIf { it.isNotBlank() && !it.equals("null", true) }?.let {
                    Text(it, color = ink.copy(alpha = .62f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(20.dp), ink.copy(alpha = .56f), iconSize = 15.sp)
        }
    }
}
