/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.palette.graphics.Palette
import coil3.Image
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.R
import com.music.vivi.ui.screens.stats.posterColors
import com.music.vivi.ui.theme.OutfitFontFamily
import com.music.vivi.ui.theme.bbhBartle
import com.music.vivi.ui.theme.getTypography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
fun RecapHubScreen(navController: NavController) {
    val viewModel: RecapHubViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.enableNotifications() else viewModel.dismissNotifications()
    }

    RecapHubContent(
        state = state,
        onBack = { navController.popBackStack() },
        onOpen = { key -> navController.navigate("wrapped/$key") { launchSingleTop = true } },
        onFilter = viewModel::selectFilter,
        onLoadMore = viewModel::loadMore,
        onRetry = viewModel::retry,
        onLoadArtwork = viewModel::loadArtwork,
        onEnableNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.enableNotifications()
            }
        },
        onDismissNotifications = viewModel::dismissNotifications,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RecapHubContent(
    state: RecapHubUiState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onFilter: (RecapFilter) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onLoadArtwork: suspend (RecapPeriod, Long) -> Unit,
    onEnableNotifications: () -> Unit,
    onDismissNotifications: () -> Unit,
) {
    val typography = remember { getTypography(OutfitFontFamily, OutfitFontFamily) }
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val dateFormatter = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
    }
    val noStories = state.wrappedItems.isEmpty() && state.recapItems.isEmpty() &&
        state.filter == RecapFilter.ALL && !state.isLoadingRecaps

    MaterialTheme(typography = typography) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.recap_hub_title), fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(R.drawable.arrow_back),
                                contentDescription = stringResource(R.string.recap_back),
                            )
                        }
                    },
                )
            },
        ) { padding ->
            if (state.isLoading || state.error) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (state.isLoading) {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.recap_loading))
                        } else {
                            Text(stringResource(R.string.recap_hub_error))
                            Button(onClick = onRetry) {
                                Text(stringResource(R.string.recap_retry))
                            }
                        }
                    }
                }
            } else {
                val inset = Modifier.padding(horizontal = 20.dp)
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (noStories) {
                        item(key = "empty") {
                            EmptyHub(
                                nextWrappedDate = state.nextWrappedDate?.format(dateFormatter),
                                nextRecapDate = state.nextRecapDate?.format(dateFormatter),
                                modifier = inset,
                            )
                        }
                    } else {
                        item(key = "wrapped_header") {
                            Column(modifier = inset, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                HubHeading(stringResource(R.string.recap_hub_wrapped))
                                HubNote(stringResource(R.string.recap_hub_wrapped_subtitle))
                            }
                        }

                        if (state.wrappedItems.isEmpty()) {
                            item(key = "wrapped_empty") {
                                state.nextWrappedDate?.let {
                                    HubNote(
                                        text = stringResource(R.string.recap_hub_next_wrapped, it.format(dateFormatter)),
                                        modifier = inset.padding(vertical = 6.dp),
                                    )
                                }
                            }
                        } else {
                            item(key = "wrapped_carousel") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(state.wrappedItems, key = { it.period.key }) { item ->
                                        LaunchedEffect(item.period.key, state.artworkGeneration) {
                                            onLoadArtwork(item.period, state.artworkGeneration)
                                        }
                                        WrappedPoster(
                                            item = item,
                                            onClick = { onOpen(item.period.key) },
                                            modifier = if (state.wrappedItems.size == 1) {
                                                Modifier.fillParentMaxWidth()
                                            } else {
                                                Modifier.width(276.dp)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "recaps_header") {
                            Column(modifier = inset.padding(top = 16.dp)) {
                                HubHeading(stringResource(R.string.recap_hub_recaps))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    RecapFilter.entries.forEach { filter ->
                                        FilterChip(
                                            selected = state.filter == filter,
                                            onClick = { onFilter(filter) },
                                            label = { Text(stringResource(filter.labelRes)) },
                                        )
                                    }
                                }
                            }
                        }

                        items(state.recapItems, key = { it.period.key }) { item ->
                            LaunchedEffect(item.period.key, state.artworkGeneration) {
                                onLoadArtwork(item.period, state.artworkGeneration)
                            }
                            CompactRecap(
                                item = item,
                                onClick = { onOpen(item.period.key) },
                                modifier = inset.fillMaxWidth(),
                            )
                        }

                        if (state.isLoadingRecaps) {
                            item(key = "loading_recaps") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                }
                            }
                        } else if (state.canLoadMore) {
                            item(key = "more_recaps") {
                                TextButton(onClick = onLoadMore, modifier = inset.fillMaxWidth()) {
                                    Text(stringResource(R.string.recap_load_more))
                                }
                            }
                        } else if (state.recapItems.isEmpty()) {
                            item(key = "empty_recaps") {
                                val date = state.nextRecapDate?.format(dateFormatter)
                                HubNote(
                                    text = if (state.filter == RecapFilter.ALL && date != null) {
                                        stringResource(R.string.recap_hub_next_recap, date)
                                    } else {
                                        stringResource(R.string.recap_hub_filter_empty)
                                    },
                                    modifier = inset.padding(vertical = 8.dp),
                                )
                            }
                        }
                    }

                    if (state.notificationOptIn) {
                        item(key = "notifications") {
                            NotificationOptInCard(
                                onEnable = onEnableNotifications,
                                onDismiss = onDismissNotifications,
                                modifier = inset.padding(top = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubHeading(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun HubNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun EmptyHub(nextWrappedDate: String?, nextRecapDate: String?, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = 26.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(
            painter = painterResource(R.drawable.sparks),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
        )
        HubHeading(stringResource(R.string.recap_hub_empty_title))
        HubNote(stringResource(R.string.recap_hub_empty_body))
        nextRecapDate?.let { HubNote(stringResource(R.string.recap_hub_next_recap, it)) }
        nextWrappedDate?.let { HubNote(stringResource(R.string.recap_hub_next_wrapped, it)) }
    }
}

@Composable
private fun WrappedPoster(item: RecapHubItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val figure = remember(item.minutes, locale) { NumberFormat.getIntegerInstance(locale).format(item.minutes) }
    var coverImage by remember(item.coverUrl) { mutableStateOf<Image?>(null) }
    val accent by produceState<Int?>(null, coverImage) {
        value = coverImage?.let { image ->
            withContext(Dispatchers.Default) {
                runCatching {
                    val palette = Palette.from(image.toBitmap())
                        .resizeBitmapArea(4_096)
                        .maximumColorCount(8)
                        .generate()
                    palette.vibrantSwatch?.rgb ?: palette.dominantSwatch?.rgb
                }.getOrNull()
            }
        }
    }
    val gradient = remember(accent) {
        val (top, bottom) = posterColors(accent)
        Brush.verticalGradient(listOf(Color(top), Color(bottom)))
    }
    val coverModel = remember(context, item.coverUrl) {
        item.coverUrl?.let { url -> ImageRequest.Builder(context).data(url).allowHardware(false).build() }
    }

    Column(
        modifier = modifier
            .heightIn(min = 340.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(gradient)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(item.period.badgeRes()).uppercase(locale),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            ReadBadge(item.status, onPoster = true)
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 142.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 180.dp, height = 142.dp)) {
                item.secondaryCoverUrl?.let { cover ->
                    HubArtwork(
                        model = cover,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(100.dp)
                            .shadow(4.dp, RoundedCornerShape(14.dp)),
                    )
                }
                HubArtwork(
                    model = coverModel,
                    modifier = Modifier
                        .align(if (item.secondaryCoverUrl == null) Alignment.Center else Alignment.BottomStart)
                        .size(136.dp)
                        .shadow(8.dp, RoundedCornerShape(14.dp)),
                    onSuccess = { coverImage = it },
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = item.label,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    text = figure,
                    fontFamily = bbhBartle,
                    fontSize = if (figure.length <= 6) 27.sp else 20.sp,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = stringResource(R.string.stats_share_minutes),
                    color = Color.White.copy(alpha = 0.90f),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            item.highlightText?.let { highlight ->
                Text(
                    text = highlight,
                    color = Color.White.copy(alpha = 0.84f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CompactRecap(item: RecapHubItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HubArtwork(model = item.coverUrl, modifier = Modifier.size(60.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(item.period.badgeRes()),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                ReadBadge(item.status)
            }
            Text(
                text = item.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            val time = stringResource(R.string.recap_summary_minutes, item.minutes)
            Text(
                text = listOfNotNull(time, item.highlightText).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            painter = painterResource(R.drawable.chevron_right_px),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun HubArtwork(
    model: Any?,
    modifier: Modifier = Modifier,
    onSuccess: ((Image) -> Unit)? = null,
) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFF36254B)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.music_note),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.8f),
            modifier = Modifier.size(24.dp),
        )
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { onSuccess?.invoke(it.result.image) },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
private fun ReadBadge(status: RecapReadState, onPoster: Boolean = false) {
    val labelRes = when (status) {
        RecapReadState.NEW -> R.string.recap_status_new
        RecapReadState.UNFINISHED -> R.string.recap_status_unfinished
        RecapReadState.SEEN -> R.string.recap_status_seen
    }
    val isNew = status == RecapReadState.NEW
    val background = when {
        onPoster && isNew -> Color(0xFFFFD4FB)
        onPoster -> Color.Black.copy(alpha = 0.26f)
        isNew -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val foreground = when {
        onPoster && isNew -> Color(0xFF351235)
        onPoster -> Color.White
        isNew -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Text(
        text = stringResource(labelRes),
        modifier = Modifier
            .clip(RoundedCornerShape(30.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = foreground,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
    )
}

private fun RecapPeriod.badgeRes(): Int = when (this) {
    is RecapPeriod.Year -> R.string.recap_hub_year
    is RecapPeriod.Season, is RecapPeriod.Half -> R.string.recap_hub_season
    is RecapPeriod.Month -> R.string.recap_hub_month
    else -> R.string.recap_hub_week
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotificationOptInCard(
    onEnable: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.recap_notifications_card_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.recap_notifications_card_desc),
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onEnable) {
                    Text(stringResource(R.string.recap_notifications_enable))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.recap_notifications_not_now))
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 393, heightDp = 820, locale = "es")
@Composable
private fun RecapHubPreview() {
    val context = LocalContext.current
    val now = LocalDateTime.of(2026, 12, 8, 12, 0)
    val locale = Locale.forLanguageTag("es-US")
    val season = RecapPeriods.previousSeason(now, locale)
    val year = RecapPeriod.Year(2025, now)
    val week = RecapPeriods.lastClosedWeek(now, locale)
    val month = RecapPeriods.previousMonth(now)

    MaterialTheme(colorScheme = darkColorScheme()) {
        RecapHubContent(
            state = RecapHubUiState(
                isLoading = false,
                wrappedItems = listOf(
                    RecapHubItem(
                        season,
                        season.label(context),
                        2_641,
                        RecapReadState.NEW,
                        179,
                        highlightText = "Afuera · Caifanes",
                    ),
                    RecapHubItem(year, year.label(context), 7_240, RecapReadState.SEEN, 257),
                ),
                recapItems = listOf(
                    RecapHubItem(
                        week,
                        week.label(context),
                        112,
                        RecapReadState.UNFINISHED,
                        18,
                        highlightText = "Eres · Café Tacvba",
                    ),
                    RecapHubItem(month, month.label(context), 734, RecapReadState.NEW, 79),
                ),
            ),
            onBack = {},
            onOpen = {},
            onFilter = {},
            onLoadMore = {},
            onRetry = {},
            onLoadArtwork = { _, _ -> },
            onEnableNotifications = {},
            onDismissNotifications = {},
        )
    }
}
