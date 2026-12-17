package com.music.vivi.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.vivi.LocalPlayerAwareWindowInsets
import com.music.vivi.R
import com.music.vivi.mimusic.MimusicCloud
import com.music.vivi.mimusic.MimusicPresence
import kotlin.math.sin
import kotlinx.coroutines.delay

private val BannerHeight = 92.dp
private val BottomGap = 16.dp
internal val PresenceBannerSpace = BannerHeight + BottomGap
private val Background = Color(0xFF1C1C21)
private val Primary = Color(0xFFF5F5F7)
private val Muted = Color(0xFFA1A1AA)

@Composable
internal fun PresenceBanner(
    card: MimusicCloud.DevicePresence?,
    onDismiss: () -> Unit,
    onListen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = card != null,
        enter = slideInVertically(tween(200)) { it / 5 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(160)) { it / 5 } + fadeOut(tween(140)),
        modifier = modifier
            .windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            )
            .padding(start = 14.dp, end = 14.dp, bottom = BottomGap),
    ) {
        var lastCard by remember { mutableStateOf(card) }
        if (card != null) SideEffect { lastCard = card }
        val shown = card ?: lastCard ?: return@AnimatedVisibility
        var live by remember(shown) { mutableStateOf(MimusicPresence.isLive(shown)) }
        LaunchedEffect(shown) {
            while (live) {
                delay(1_000)
                live = MimusicPresence.isLive(shown)
            }
        }
        Surface(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().height(BannerHeight),
            shape = RoundedCornerShape(28.dp),
            color = Background,
            border = BorderStroke(1.dp, Color(0xFF303036)),
            shadowElevation = 3.dp,
        ) {
            Column(
                modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 5.dp, bottom = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                StatusRow(shown.deviceLabel, live, card != null, onDismiss)
                TrackRow(shown, card != null, onListen)
            }
        }
    }
}

@Composable
private fun StatusRow(label: String, live: Boolean, enabled: Boolean, onDismiss: () -> Unit) {
    val phone = label.equals(MimusicCloud.DEVICE_LABEL, ignoreCase = true) || label.equals("phone", ignoreCase = true)
    val device = stringResource(if (phone) R.string.mimusic_presence_phone else R.string.mimusic_presence_laptop)
    Row(
        modifier = Modifier.fillMaxWidth().height(32.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (phone) Icons.Rounded.PhoneAndroid else Icons.Rounded.Laptop,
                contentDescription = null,
                tint = if (live) Primary else Muted,
                modifier = Modifier.size(18.dp),
            )
            Box(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 4.dp)
                    .size(15.dp)
                    .background(if (live) Color(0xFF2A2118) else Color(0xFF2A2A30), CircleShape)
                    .border(1.5.dp, Background, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (live) {
                    Equalizer()
                } else {
                    Icon(Icons.Rounded.Pause, null, Modifier.size(9.dp), tint = Muted)
                }
            }
        }
        Text(
            text = stringResource(if (live) R.string.mimusic_presence_live else R.string.mimusic_presence_paused, device),
            modifier = Modifier.weight(1f),
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFFD4D4D8),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, stringResource(R.string.close), Modifier.size(15.dp), tint = Muted)
        }
    }
}

@Composable
private fun Equalizer() {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val phase = if (scale?.scaleFactor == 0f) {
        null
    } else {
        rememberInfiniteTransition(label = "presence").animateFloat(
            initialValue = 0f,
            targetValue = 2f * kotlin.math.PI.toFloat(),
            animationSpec = infiniteRepeatable(tween(1250, easing = LinearEasing)),
            label = "equalizer",
        )
    }
    Canvas(Modifier.size(9.dp)) {
        repeat(3) { index ->
            val height = 4.5f + 1.7f * sin((phase?.value ?: 0f) + index * 2.1f)
            val x = (1.5f + index * 3f).dp.toPx()
            drawLine(
                color = Color(0xFFE08A1E),
                start = Offset(x, 8.dp.toPx()),
                end = Offset(x, (8f - height).dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun TrackRow(card: MimusicCloud.DevicePresence, enabled: Boolean, onListen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(44.dp).padding(end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = card.videoId?.takeIf { it.isNotBlank() }?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" },
            contentDescription = null,
            modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF2A2A30)),
            contentScale = ContentScale.Crop,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = card.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.no_title),
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = card.artist?.takeIf { it.isNotBlank() } ?: stringResource(R.string.unknown_artist),
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Normal,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val shape = RoundedCornerShape(16.dp)
        Box(
            modifier = Modifier.height(32.dp)
                .border(1.dp, Color(0xFF4A4A52), shape)
                .clip(shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onListen)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.mimusic_presence_listen),
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
