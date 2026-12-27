package com.lladlam.melox.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.lladlam.melox.core.music.model.MusicSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun BoxScope.AvatarMembership(source: MusicSource) {
    val label = serviceMembership(source) ?: return
    val text = when {
        label.contains("超级大会员") -> "SVIP"
        label.contains("大会员") -> "大会员"
        label.contains("SVIP", ignoreCase = true) || label.contains("超级") -> "SVIP"
        label == "Premium" -> "PRE"
        else -> "VIP"
    }
    Text(
        text,
        Modifier.align(Alignment.BottomEnd).offset(x = 2.dp, y = 1.dp)
            .background(if (source == MusicSource.Bilibili) Color(0xFFFFC9DE) else Color(0xFFFFE2A6), CircleShape)
            .padding(horizontal = 4.dp, vertical = 1.dp)
            .semantics { contentDescription = label },
        color = Color(0xFF573007), fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
    )
}

@Composable
internal fun MembershipBadge(label: String) {
    Text(label, Modifier.background(Color(0xFFFFE2A6), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
        color = Color(0xFF663A09), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** Distinct from an account badge. Keep titles and content descriptions unmodified. */
@Composable
internal fun TrackTitle(vipOnly: Boolean, title: @Composable () -> Unit) {
    if (!vipOnly) {
        title()
        return
    }
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "VIP",
            Modifier.padding(end = 5.dp).background(Color(0xFFFFE2A6), CircleShape)
                .padding(horizontal = 5.dp, vertical = 1.dp)
                .semantics { contentDescription = "会员歌曲" },
            color = Color(0xFF663A09), fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        title()
    }
}
