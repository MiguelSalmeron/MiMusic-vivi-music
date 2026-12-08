/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

import android.app.Activity
import android.content.ClipData
import android.content.Intent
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
import androidx.core.content.FileProvider
import com.music.vivi.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private data class SharePage(
    val design: StatsShareDesign,
    val bitmap: Bitmap,
    val description: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsShareSheet(
    model: StatsShareModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val designs = remember(model) {
        shareDesigns(
            hasListening = model.figureValue.isNotBlank() && model.figureValue != "0",
            hasSong = !model.songTitle.isNullOrBlank(),
            hasArtist = !model.artistName.isNullOrBlank(),
            lineupCount = model.lineup.size,
        )
    }
    var attempt by remember(model) { mutableIntStateOf(0) }
    var pages by remember(model) { mutableStateOf<List<SharePage>?>(null) }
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
                        onShare = { page ->
                            scope.launch {
                                shareBitmap(context, page.bitmap, page.design.name.lowercase())
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShareDesignPager(
    pages: List<SharePage>,
    onShare: (SharePage) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { pages.size })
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
        Text(stringResource(R.string.share))
    }
}

private fun describe(design: StatsShareDesign, model: StatsShareModel): String = when (design) {
    StatsShareDesign.TIME -> listOf(model.figureValue, model.figureUnit, model.periodLabel)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    StatsShareDesign.SONG -> listOfNotNull(model.songTitle, model.songArtist).joinToString(", ")
    StatsShareDesign.ARTIST -> listOfNotNull(model.artistName, model.periodLabel).joinToString(", ")
    StatsShareDesign.LINEUP -> model.lineup.joinToString(", ") { it.title }.ifBlank { model.periodLabel }
}

private suspend fun shareBitmap(context: android.content.Context, bitmap: Bitmap, name: String) {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "images").apply { mkdirs() }
        val file = File(dir, "mimusic-$name-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, context.getString(R.string.share))
    if (context !is Activity) {
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}
