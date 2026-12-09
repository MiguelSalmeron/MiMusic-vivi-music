/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.vivi.R
import com.music.vivi.ui.utils.shareBitmapAsPng
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class SharePage(
    val design: StatsShareDesign,
    val bitmap: Bitmap,
    val description: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsShareSheet(
    model: StatsShareModel,
    initialDesign: StatsShareDesign = StatsShareDesign.TIME,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val designs = remember(model) {
        shareDesigns(
            hasListening = model.figureValue.isNotBlank() && model.figureValue != "0",
            hasProfile = !model.profileTitle.isNullOrBlank() && !model.profileMetric.isNullOrBlank(),
            hasSong = !model.songTitle.isNullOrBlank(),
            hasArtist = !model.artistName.isNullOrBlank(),
            lineupCount = model.lineup.size,
        )
    }
    var attempt by remember(model) { mutableIntStateOf(0) }
    var pages by remember(model) { mutableStateOf<List<SharePage>?>(null) }
    var isSharing by remember(model) { mutableStateOf(false) }
    var shareFailed by remember(model) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(model, attempt, designs) {
        if (designs.isEmpty()) {
            pages = emptyList()
            return@LaunchedEffect
        }
        pages = null
        val rendered = mutableListOf<SharePage>()
        try {
            for (design in designs) {
                val bitmap = StatsShareRenderer.render(context, design, model)
                rendered += SharePage(design, bitmap, describe(design, model))
            }
            pages = rendered
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            pages = rendered
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = model.periodLabel.ifBlank { stringResource(R.string.share) },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(16.dp))
            when {
                designs.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.stats_share_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 36.dp),
                    )
                }
                pages == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                pages.orEmpty().isEmpty() -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.stats_share_failed),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        )
                        TextButton(onClick = { attempt += 1 }) {
                            Text(stringResource(R.string.stats_retry))
                        }
                    }
                }
                else -> {
                    ShareDesignPager(
                        pages = pages.orEmpty(),
                        initialPage = pages.orEmpty().indexOfFirst { it.design == initialDesign }.coerceAtLeast(0),
                        isSharing = isSharing,
                        onShare = { page ->
                            if (!isSharing) {
                                isSharing = true
                                shareFailed = false
                                scope.launch {
                                    try {
                                        shareBitmapAsPng(context, page.bitmap, page.design.name.lowercase())
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        shareFailed = true
                                    } finally {
                                        isSharing = false
                                    }
                                }
                            }
                        },
                    )
                    if (shareFailed) {
                        Text(
                            text = stringResource(R.string.recap_share_failed),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShareDesignPager(
    pages: List<SharePage>,
    initialPage: Int = 0,
    isSharing: Boolean,
    onShare: (SharePage) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { pages.size })
    HorizontalPager(
        state = pagerState,
        contentPadding = PaddingValues(horizontal = 72.dp),
        pageSpacing = 16.dp,
        modifier = Modifier.fillMaxWidth(),
    ) { page ->
        val item = pages[page]
        Image(
            bitmap = item.bitmap.asImageBitmap(),
            contentDescription = item.description,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 16f)
                .clip(RoundedCornerShape(22.dp)),
        )
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        pages.forEachIndexed { index, _ ->
            val selected = pagerState.currentPage == index
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(if (selected) 18.dp else 6.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                    ),
            )
        }
    }
    Spacer(Modifier.height(18.dp))
    Button(
        enabled = !isSharing,
        onClick = {
            val page = pages.getOrNull(pagerState.currentPage) ?: return@Button
            onShare(page)
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Text(stringResource(if (isSharing) R.string.recap_share_preparing else R.string.share))
    }
}

private fun describe(design: StatsShareDesign, model: StatsShareModel): String = when (design) {
    StatsShareDesign.TIME -> listOf(model.figureValue, model.figureUnit, model.periodLabel)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    StatsShareDesign.PROFILE -> listOfNotNull(model.profileTitle, model.profileMetric, model.periodLabel)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    StatsShareDesign.SONG -> listOfNotNull(model.songTitle, model.songArtist).joinToString(", ")
    StatsShareDesign.ARTIST -> listOfNotNull(model.artistName, model.periodLabel).joinToString(", ")
    StatsShareDesign.LINEUP -> model.lineup.joinToString(", ") { it.title }.ifBlank { model.periodLabel }
}
