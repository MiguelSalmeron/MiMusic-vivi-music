package com.music.vivi.ui.screens.wrapped.pages

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.vivi.ui.screens.wrapped.components.LocalReduceMotion
import com.music.vivi.ui.theme.bbhBartle
import kotlinx.coroutines.delay

@Composable
internal fun Modifier.storyEntrance(isVisible: Boolean, order: Int = 0): Modifier {
    if (LocalReduceMotion.current) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(isVisible, order) {
        if (isVisible) {
            delay(order * 50L)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
            )
        } else {
            progress.snapTo(0f)
        }
    }
    return graphicsLayer {
        val fraction = progress.value
        alpha = (0.70f + 0.30f * fraction).coerceAtMost(1f)
        scaleX = 0.965f + 0.035f * fraction
        scaleY = scaleX
        translationY = 6.dp.toPx() * (1f - fraction)
    }
}

@Composable
internal fun StoryPageColumn(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
internal fun StoryNumber(
    value: String,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val baseStyle = MaterialTheme.typography.displayLarge.copy(
        fontFamily = bbhBartle,
        fontWeight = FontWeight.Normal,
        fontSize = 78.sp,
        color = Color.White,
        textAlign = TextAlign.Center,
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val style = remember(value, width, textMeasurer, baseStyle) {
            var candidate = baseStyle
            while (candidate.fontSize > 18.sp && textMeasurer.measure(value, candidate).size.width > width) {
                candidate = candidate.copy(fontSize = (candidate.fontSize.value * 0.9f).coerceAtLeast(18f).sp)
            }
            candidate.copy(lineHeight = candidate.fontSize * 1.10f)
        }
        Text(
            text = value,
            style = style,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun StoryMetricPage(
    heading: String,
    value: String,
    unit: String,
    isVisible: Boolean,
) {
    StoryPageColumn {
        Text(
            text = heading,
            modifier = Modifier.storyEntrance(isVisible),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        StoryNumber(value, Modifier.storyEntrance(isVisible, 1))
        Spacer(Modifier.height(8.dp))
        Text(
            text = unit,
            modifier = Modifier.storyEntrance(isVisible, 2),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun StoryCoverPage(
    heading: String,
    title: String,
    artwork: String?,
    @DrawableRes fallbackIcon: Int,
    isVisible: Boolean,
    subtitle: String? = null,
    detail: String? = null,
    coverShape: Shape = RoundedCornerShape(18.dp),
) {
    StoryPageColumn {
        Text(
            text = heading,
            modifier = Modifier.storyEntrance(isVisible),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.9f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        StoryArtwork(
            artwork = artwork,
            fallbackIcon = fallbackIcon,
            shape = coverShape,
            modifier = Modifier
                .storyEntrance(isVisible, 1)
                .widthIn(max = 256.dp)
                .fillMaxWidth()
                .aspectRatio(1f),
        )
        Spacer(Modifier.height(22.dp))
        Text(
            text = title,
            modifier = Modifier.storyEntrance(isVisible, 2),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                modifier = Modifier.storyEntrance(isVisible, 3),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.86f),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = detail,
                modifier = Modifier.storyEntrance(isVisible, 4),
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.83f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal data class StoryRankItem(val title: String, val detail: String?, val artwork: String?)

@Composable
internal fun StoryRankingPage(
    heading: String,
    items: List<StoryRankItem>,
    @DrawableRes fallbackIcon: Int,
    isVisible: Boolean,
    coverShape: Shape = RoundedCornerShape(8.dp),
) {
    StoryPageColumn {
        Text(
            text = heading,
            modifier = Modifier.storyEntrance(isVisible),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items.forEachIndexed { index, item ->
                Row(
                    modifier = Modifier.fillMaxWidth().storyEntrance(isVisible, index + 1),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = (index + 1).toString(),
                        fontFamily = bbhBartle,
                        fontSize = 26.sp,
                        color = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.width(32.dp),
                        textAlign = TextAlign.Center,
                    )
                    StoryArtwork(
                        artwork = item.artwork,
                        fallbackIcon = fallbackIcon,
                        shape = coverShape,
                        modifier = Modifier.size(54.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        item.detail?.takeIf(String::isNotBlank)?.let { detail ->
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryArtwork(
    artwork: String?,
    @DrawableRes fallbackIcon: Int,
    shape: Shape,
    modifier: Modifier,
) {
    val placeholder = painterResource(fallbackIcon)
    Box(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.20f), shape),
    ) {
        AsyncImage(
            model = artwork,
            placeholder = placeholder,
            fallback = placeholder,
            error = placeholder,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}
