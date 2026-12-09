/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.ListenerProfile
import com.music.vivi.ui.screens.wrapped.ListenerProfileKind
import com.music.vivi.ui.screens.wrapped.RecapReadState
import com.music.vivi.ui.theme.bbhBartle
import com.music.vivi.viewmodels.RecapCardUiState

private val PosterInk = Color(0xFF14081C)
private val PosterMid = Color(0xFF4A1868)
private val PosterNight = Color(0xFF121A33)

@Composable
fun StatsWrappedHero(
    periodLabel: String,
    figureValue: String?,
    figureUnit: String,
    figureExtra: String?,
    countsLabel: String,
    emptyLabel: String?,
    coverUrl: String?,
    onShare: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val textEnd = if (coverUrl.isNullOrBlank()) 72.dp else 140.dp
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .heightIn(min = 232.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF1B0C30), PosterMid, PosterNight),
                ),
            ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                color = Color(0x55C43B86),
                radius = size.minDimension * 0.55f,
                center = Offset(size.width * 0.92f, size.height * 0.02f),
            )
            drawCircle(
                color = Color(0x403A6BFF),
                radius = size.minDimension * 0.42f,
                center = Offset(size.width * 0.04f, size.height),
            )
        }
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .size(124.dp)
                    .clip(RoundedCornerShape(20.dp)),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.82f)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(PosterInk, Color(0xE614081C), Color(0x0014081C)),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 22.dp, end = textEnd, top = 20.dp, bottom = 20.dp),
        ) {
            if (figureValue != null) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = figureValue,
                        fontFamily = bbhBartle,
                        fontSize = if (figureValue.length >= 4) 46.sp else 64.sp,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = figureUnit,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 10.dp),
                        maxLines = 1,
                    )
                }
                if (!figureExtra.isNullOrBlank()) {
                    Text(
                        text = figureExtra,
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (!emptyLabel.isNullOrBlank()) {
                Text(
                    text = emptyLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (periodLabel.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = periodLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (countsLabel.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = countsLabel,
                    color = Color.White.copy(alpha = 0.88f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onShare != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable(role = Role.Button, onClick = onShare),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.IosShare,
                    contentDescription = stringResource(R.string.share),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
fun StatsRecapTile(
    card: RecapCardUiState,
    onClick: () -> Unit,
    onSecondaryClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val badge = when {
        !card.isClosed && card.readStatus == RecapReadState.UNFINISHED ->
            stringResource(R.string.recap_status_in_progress_unfinished)
        !card.isClosed && card.readStatus == RecapReadState.SEEN ->
            stringResource(R.string.recap_status_in_progress_seen)
        !card.isClosed -> stringResource(R.string.recap_status_in_progress)
        card.readStatus == RecapReadState.NEW -> stringResource(R.string.recap_status_new)
        card.readStatus == RecapReadState.UNFINISHED -> stringResource(R.string.recap_status_unfinished)
        else -> stringResource(R.string.recap_status_seen)
    }
    val detail = if (card.isReady) {
        pluralStringResource(R.plurals.minute, card.minutes.toInt(), card.minutes.toInt())
    } else {
        val missingMin = (card.targetMinutes - card.minutes).coerceAtLeast(0)
        val missingSongs = (card.targetSongs - card.songsCount).coerceAtLeast(0)
        stringResource(R.string.recap_missing, missingMin, missingSongs)
    }
    val cta = when {
        card.isReady && card.isClosed && card.readStatus == RecapReadState.SEEN ->
            stringResource(R.string.stats_recap_cta_relive)
        card.isReady -> stringResource(R.string.stats_recap_cta_explore)
        else -> stringResource(R.string.stats_recap_cta_in_progress)
    }

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF1B0C30), PosterNight)))
                .clickable(role = Role.Button, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 18.dp, top = 16.dp, bottom = 16.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = stringResource(card.titleRes),
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = card.periodLabel,
                    color = Color.White.copy(alpha = 0.88f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$badge · $detail",
                    color = Color.White.copy(alpha = 0.88f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = cta,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        painter = painterResource(R.drawable.arrow_forward),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .padding(start = 2.dp)
                            .size(16.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(108.dp)
                    .fillMaxHeight()
                    .background(Color(0xFF2A1248)),
                contentAlignment = Alignment.Center,
            ) {
                if (!card.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = card.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.sparks),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
        if (onSecondaryClick != null && card.secondaryLabelRes != null) {
            Text(
                text = stringResource(card.secondaryLabelRes),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 8.dp, start = 4.dp)
                    .clickable(role = Role.Button, onClick = onSecondaryClick),
            )
        }
    }
}

@Composable
fun StatsProfileCard(
    profile: ListenerProfile,
    periodLabel: String,
    peakLabel: String?,
    bestDayLabel: String?,
    onShareProfile: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val accentColor = profileAccentColor(profile.kind)
    val metricSize = if (profile.metric >= 100L) 32.sp else 40.sp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF170D29), Color(0xFF21163A)),
                ),
            )
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.10f),
                shape = RoundedCornerShape(26.dp),
            ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                color = accentColor,
                radius = size.minDimension * 0.62f,
                center = Offset(size.width * 0.90f, size.height * 0.12f),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(profileIconRes(profile.kind)),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.stats_profile_card_title),
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (periodLabel.isNotBlank()) {
                        Text(
                            text = periodLabel,
                            color = Color.White.copy(alpha = 0.64f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onShareProfile != null) {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable(role = Role.Button, onClick = onShareProfile)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.stats_profile_share),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(profile.titleRes),
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(profile.descriptionRes, profile.metric),
                        color = Color.White.copy(alpha = 0.84f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = profile.metric.toString(),
                        fontFamily = bbhBartle,
                        fontSize = metricSize,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (profile.isPercent) {
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = "%",
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 5.dp),
                            maxLines = 1,
                        )
                    }
                }
            }

            if (!peakLabel.isNullOrBlank() || !bestDayLabel.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!peakLabel.isNullOrBlank()) {
                        ProfileInsightChip(
                            iconRes = R.drawable.timer,
                            text = peakLabel,
                        )
                    }
                    if (!bestDayLabel.isNullOrBlank()) {
                        ProfileInsightChip(
                            iconRes = R.drawable.trending_up,
                            text = bestDayLabel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileInsightChip(
    @DrawableRes iconRes: Int,
    text: String,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.88f),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.92f),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@DrawableRes
private fun profileIconRes(kind: ListenerProfileKind): Int = when (kind) {
    ListenerProfileKind.LATE_NIGHT -> R.drawable.bedtime
    ListenerProfileKind.ALBUMS -> R.drawable.album
    ListenerProfileKind.REPEATER -> R.drawable.repeat
    ListenerProfileKind.EXPLORER -> R.drawable.explore_outlined
    ListenerProfileKind.DEVOTED -> R.drawable.person
    ListenerProfileKind.CURIOUS -> R.drawable.sparks
}

private fun profileAccentColor(kind: ListenerProfileKind): Color = when (kind) {
    ListenerProfileKind.LATE_NIGHT -> Color(0x4D5B6CFF)
    ListenerProfileKind.ALBUMS -> Color(0x4DB84592)
    ListenerProfileKind.REPEATER -> Color(0x4DE06D53)
    ListenerProfileKind.EXPLORER -> Color(0x4D2EA89C)
    ListenerProfileKind.DEVOTED -> Color(0x4DD94B6A)
    ListenerProfileKind.CURIOUS -> Color(0x4D3D9BE9)
}
