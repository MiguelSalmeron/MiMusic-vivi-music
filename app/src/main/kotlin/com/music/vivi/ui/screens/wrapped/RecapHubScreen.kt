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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.music.vivi.R

enum class HubCategoryFilter {
    ALL,
    WEEKS,
    MONTHS,
    OTHER,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapHubScreen(navController: NavController) {
    val viewModel: RecapHubViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf(HubCategoryFilter.ALL) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // The worker also exits silently if the permission is denied.
        viewModel.enableNotifications()
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.enableNotifications()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recap_hub_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back),
                            contentDescription = stringResource(R.string.recap_back),
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        when {
            state.isLoading -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.recap_loading))
                    }
                }
            }

            state.error -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center,
                ) {
                    Button(onClick = viewModel::retry) {
                        Text(stringResource(R.string.recap_retry))
                    }
                }
            }

            !state.hasData -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.recap_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = paddingValues.calculateTopPadding() + 8.dp,
                        bottom = paddingValues.calculateBottomPadding() + 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "hero") {
                        Text(
                            text = stringResource(R.string.recap_hub_hero_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.recap_hub_hero_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    item(key = "category_filters") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            item {
                                FilterChip(
                                    selected = selectedCategory == HubCategoryFilter.ALL,
                                    onClick = { selectedCategory = HubCategoryFilter.ALL },
                                    label = { Text(stringResource(R.string.filter_all)) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = selectedCategory == HubCategoryFilter.WEEKS,
                                    onClick = { selectedCategory = HubCategoryFilter.WEEKS },
                                    label = { Text(stringResource(R.string.weeks)) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = selectedCategory == HubCategoryFilter.MONTHS,
                                    onClick = { selectedCategory = HubCategoryFilter.MONTHS },
                                    label = { Text(stringResource(R.string.months)) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = selectedCategory == HubCategoryFilter.OTHER,
                                    onClick = { selectedCategory = HubCategoryFilter.OTHER },
                                    label = { Text(stringResource(R.string.recap_section_other_periods)) },
                                )
                            }
                        }
                    }

                    val matchesFilter: (RecapHubItem) -> Boolean = { item ->
                        when (selectedCategory) {
                            HubCategoryFilter.ALL -> true
                            HubCategoryFilter.WEEKS -> item.period is RecapPeriod.Week
                            HubCategoryFilter.MONTHS -> item.period is RecapPeriod.Month
                            HubCategoryFilter.OTHER -> item.period !is RecapPeriod.Week && item.period !is RecapPeriod.Month
                        }
                    }

                    state.hero?.takeIf(matchesFilter)?.let { hero ->
                        item(key = "hero_card") {
                            FeaturedRecapCard(
                                item = hero,
                                onClick = { navController.navigate("wrapped/${hero.period.key}") },
                            )
                        }
                    }

                    state.today?.takeIf(matchesFilter)?.let { today ->
                        item(key = "today") {
                            RecapCard(
                                item = today,
                                onClick = { navController.navigate("wrapped/${today.period.key}") },
                            )
                        }
                    }

                    state.yesterday?.takeIf(matchesFilter)?.let { yesterday ->
                        item(key = "yesterday") {
                            RecapCard(
                                item = yesterday,
                                onClick = { navController.navigate("wrapped/${yesterday.period.key}") },
                            )
                        }
                    }

                    val filteredInProgress = state.inProgress.filter(matchesFilter)
                    if (filteredInProgress.isNotEmpty()) {
                        item(key = "in_progress_header") {
                            SectionHeader(stringResource(R.string.recap_section_in_progress))
                        }
                        items(filteredInProgress, key = { "progress_${it.period.key}" }) { item ->
                            RecapCard(
                                item = item,
                                onClick = { navController.navigate("wrapped/${item.period.key}") },
                            )
                        }
                    }

                    state.archive.forEach { yearGroup ->
                        val filteredItems = yearGroup.items.filter(matchesFilter)
                        if (filteredItems.isNotEmpty()) {
                            item(key = "archive_${yearGroup.year}") {
                                SectionHeader("${stringResource(R.string.recap_section_archive)} · ${yearGroup.year}")
                            }
                            items(filteredItems, key = { "archive_${it.period.key}" }) { item ->
                                RecapCard(
                                    item = item,
                                    onClick = { navController.navigate("wrapped/${item.period.key}") },
                                )
                            }
                        }
                    }

                    if (state.canLoadMore) {
                        item(key = "archive_load_more") {
                            TextButton(
                                onClick = viewModel::loadMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.recap_load_more))
                            }
                        }
                    }

                    state.history?.let { history ->
                        item(key = "history_header") {
                            SectionHeader(stringResource(R.string.recap_section_story))
                        }
                        item(key = "history_card") {
                            RecapCard(
                                item = history,
                                onClick = { navController.navigate("wrapped/${history.period.key}") },
                            )
                        }
                    }

                    if (state.notificationOptIn) {
                        item(key = "notifications") {
                            NotificationOptInCard(
                                onEnable = requestNotifications,
                                onDismiss = viewModel::dismissNotifications,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 16.dp),
    )
}

@Composable
private fun StatusLabel(status: RecapStatus) {
    val text = when (status) {
        RecapStatus.NEW -> stringResource(R.string.recap_status_new)
        RecapStatus.IN_PROGRESS -> stringResource(R.string.recap_status_in_progress)
        RecapStatus.SEEN -> stringResource(R.string.recap_status_seen)
        RecapStatus.UNFINISHED -> stringResource(R.string.recap_status_unfinished)
        RecapStatus.LOCKED -> stringResource(R.string.recap_below_threshold_title)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun RecapCard(
    item: RecapHubItem,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                StatusLabel(item.status)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.recap_summary_minutes, item.minutes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.status == RecapStatus.LOCKED) {
                Text(
                    text = stringResource(
                        R.string.recap_missing,
                        item.missingMinutes,
                        item.missingSongs,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun FeaturedRecapCard(
    item: RecapHubItem,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = stringResource(R.string.recap_card_ready, item.label),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.recap_summary_minutes, item.minutes),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onClick) {
                Text(stringResource(R.string.open))
            }
        }
    }
}

@Composable
private fun NotificationOptInCard(
    onEnable: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.recap_notifications_card_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.recap_notifications_card_desc),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
