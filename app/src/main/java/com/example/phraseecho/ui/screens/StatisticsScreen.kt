package com.example.phraseecho.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phraseecho.domain.StatisticsStrings
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.model.PeriodFilter
import com.example.phraseecho.domain.model.StatisticsSnapshot
import com.example.phraseecho.ui.components.AddedCompletedChart
import com.example.phraseecho.ui.components.CategoryFilterMenu
import com.example.phraseecho.ui.components.DailyTrainingChart
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.StatisticsUiState
import com.example.phraseecho.ui.viewmodel.StatisticsViewModel
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StatisticsScreen(onNavigateBack: () -> Unit, viewModel: StatisticsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val categoryCounts by viewModel.categoryCounts.collectAsStateWithLifecycle()
    val selectedPeriod by viewModel.selectedPeriod.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val uiStrings = UiStrings.forLocale(locale)
    val strings = StatisticsStrings.forLocale(locale)
    val colors = PhraseEchoColors.current

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val categoryName = when {
        selectedCategoryId == null -> uiStrings.filterAll
        categories.find { it.id == selectedCategoryId }?.isDefault == 1 -> uiStrings.categoryGeneral
        else -> categories.find { it.id == selectedCategoryId }?.name ?: uiStrings.filterAll
    }
    Scaffold(
        containerColor = colors.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(uiStrings.statsTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                },
                actions = {
                    val counts = categoryCounts.mapValues { (_, countInfo) -> countInfo.currentCount }
                    CategoryFilterMenu(
                        categoryName = categoryName,
                        selectedCategoryId = selectedCategoryId,
                        categories = categories,
                        categoryCounts = counts,
                        allCount = counts.values.sum(),
                        uiStrings = uiStrings,
                        onCategorySelected = viewModel::setCategory
                    )
                },
                navigationIcon = { IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, uiStrings.permissionCancel) } },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = colors.background)
            )
        }
    ) { padding ->
        when (val current = state) {
            StatisticsUiState.Loading -> StatisticsLoading(Modifier.padding(padding))
            StatisticsUiState.Empty -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Text(uiStrings.settingsLearningLanguageUnavailable, color = colors.secondaryText) }
            is StatisticsUiState.Error -> Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(uiStrings.libraryLoadError, color = colors.secondaryText); Spacer(Modifier.height(12.dp)); Button(onClick = viewModel::refresh) { Text(uiStrings.retry) }
            }
            is StatisticsUiState.Content -> StatisticsContent(
                snapshot = current.snapshot,
                strings = strings,
                selectedPeriod = selectedPeriod,
                onPeriodSelected = viewModel::onPeriodSelected,
                modifier = Modifier.padding(padding)
            )
        }
    }
}

@Composable
private fun StatisticsLoading(modifier: Modifier = Modifier) {
    // Keep the scaffold background unchanged while the single statistics query runs.
    Box(modifier.fillMaxSize())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatisticsContent(
    snapshot: StatisticsSnapshot,
    strings: StatisticsStrings,
    selectedPeriod: PeriodFilter,
    onPeriodSelected: (PeriodFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    val locale = LocalConfiguration.current.locales[0]
    val integer = remember(locale) { NumberFormat.getIntegerInstance(locale) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp)
    ) {
        // Section 1: Today's Practice (Practiced & Due + Permanent Quality Breakdown)
        item {
            StatisticsSection(strings.todayTitle) {
            val reviewed = snapshot.today.completedOpportunities
            val radio = snapshot.today.radioCount
            val trainable = snapshot.today.currentlyTrainable

            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                // Header metrics: Practiced & Due aligned to the 2-column grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    InlineStatItem(
                        label = strings.practicedCountLabel,
                        value = integer.format(reviewed),
                        modifier = Modifier.weight(1f)
                    )
                    InlineStatItem(
                        label = strings.dueCountLabel,
                        value = integer.format(trainable),
                        modifier = Modifier.weight(1f)
                    )
                }

                // Permanent Quality Breakdown: Good / Fuzzy / Forgot & Thin SegmentedBar
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BreakdownMetric(
                        value = integer.format(snapshot.today.good),
                        label = strings.good,
                        color = colors.secondary
                    )
                    BreakdownMetric(
                        value = integer.format(snapshot.today.fuzzy),
                        label = strings.fuzzy,
                        color = colors.secondaryText
                    )
                    BreakdownMetric(
                        value = integer.format(snapshot.today.forgot),
                        label = strings.forgot,
                        color = colors.secondaryText
                    )
                }
                Spacer(Modifier.height(8.dp))
                SegmentedBar(
                    values = listOf(snapshot.today.good, snapshot.today.fuzzy, snapshot.today.forgot),
                    colors = listOf(colors.secondary, colors.secondary.copy(alpha = 0.55f), colors.secondary.copy(alpha = 0.25f)),
                    description = "${strings.good} ${snapshot.today.good}, ${strings.fuzzy} ${snapshot.today.fuzzy}, ${strings.forgot} ${snapshot.today.forgot}"
                )

                // Optional continuous listening & overdue unstarted row
                val overdue = snapshot.recentPhrases.overdueUnstarted
                if (radio > 0 || overdue > 0) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (radio > 0) {
                            Text(
                                text = strings.continuousToday.format(radio),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Normal,
                                fontSize = 11.5.sp,
                                color = colors.secondaryText,
                                letterSpacing = 0.25.sp
                            )
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }
                        if (overdue > 0) {
                            Text(
                                text = strings.overdueUnstartedFormat.format(overdue),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Normal,
                                fontSize = 11.5.sp,
                                color = colors.warning,
                                letterSpacing = 0.2.sp
                            )
                        }
                    }
                }
            }
            }
        }

        // Section 2: Practice Trend (7-Day / 30-Day Segmented Curve & 2x2 Metrics)
        item {
            val added = if (selectedPeriod == PeriodFilter.SEVEN_DAYS) {
                snapshot.training30Days.addedLast7Days
            } else {
                snapshot.training30Days.addedLast30Days
            }
            val practiced = if (selectedPeriod == PeriodFilter.SEVEN_DAYS) {
                snapshot.training30Days.distinctEntriesLast7Days
            } else {
                snapshot.training30Days.distinctEntries
            }
            val completed = if (selectedPeriod == PeriodFilter.SEVEN_DAYS) {
                snapshot.training30Days.completedLast7Days
            } else {
                snapshot.training30Days.completedLast30Days
            }
            val nearlyComplete = if (selectedPeriod == PeriodFilter.SEVEN_DAYS) {
                snapshot.training30Days.nearlyCompleteLast7Days
            } else {
                snapshot.training30Days.nearlyCompleteLast30Days
            }
            val radio = if (selectedPeriod == PeriodFilter.SEVEN_DAYS) {
                snapshot.training30Days.radioDistinctLast7Days
            } else {
                snapshot.training30Days.radioDistinctLast30Days
            }

            StatisticsSection(
                title = strings.trendTitle,
                headerTrailing = {
                    PeriodCapsuleToggle(
                        selectedPeriod = selectedPeriod,
                        onPeriodSelected = onPeriodSelected,
                        period7dLabel = strings.period7d,
                        period30dLabel = strings.period30d
                    )
                }
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val chartData = if (selectedPeriod == PeriodFilter.SEVEN_DAYS) {
                        snapshot.training30Days.daily.takeLast(7)
                    } else {
                        snapshot.training30Days.daily
                    }

                    DailyTrainingChart(
                        data = chartData,
                        contentDescription = strings.trainingChartDescription
                    )

                    Spacer(Modifier.height(18.dp))

                    // 2x2 Metric Grid (Inline horizontal, left-aligned, zero line-wrap, zero layout shift)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        InlineStatItem(
                            label = strings.addedCountLabel,
                            value = integer.format(added),
                            modifier = Modifier.weight(1f)
                        )
                        InlineStatItem(
                            label = strings.practicedCountLabel,
                            value = integer.format(practiced),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        InlineStatItem(
                            label = strings.recentNearlyCompleteLabel,
                            value = integer.format(nearlyComplete),
                            modifier = Modifier.weight(1f)
                        )
                        InlineStatItem(
                            label = strings.recentCompletedLabel,
                            value = integer.format(completed),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (radio > 0) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = strings.continuousCovered.format(radio),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Normal,
                            fontSize = 11.5.sp,
                            color = colors.secondaryText,
                            letterSpacing = 0.25.sp,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Section 3: Library Flow (Macro Intake vs Completed Balance)
        item {
            StatisticsSection(strings.flowTitle) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = strings.flowWindowLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Normal,
                    fontSize = 11.5.sp,
                    color = colors.secondaryText,
                    letterSpacing = 0.25.sp
                )
                LegendDot(colors.secondary, strings.addedCountLabel)
                LegendDot(
                    colors.secondary.copy(alpha = 0.72f),
                    strings.recentCompletedLabel,
                    dashed = true
                )
            }
            Spacer(Modifier.height(8.dp))
            AddedCompletedChart(
                data = snapshot.addedCompleted.daily,
                contentDescription = strings.addedCompletedChartDescription,
                addedLabel = strings.addedCountLabel,
                completedLabel = strings.recentCompletedLabel
            )
            }
        }
    }
}

@Composable
private fun PeriodCapsuleToggle(
    selectedPeriod: PeriodFilter,
    onPeriodSelected: (PeriodFilter) -> Unit,
    period7dLabel: String,
    period30dLabel: String,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    val trackShape = RoundedCornerShape(16.dp)
    val itemShape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(trackShape)
            .background(colors.controlTrack)
            .selectableGroup()
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(
            PeriodFilter.SEVEN_DAYS to period7dLabel,
            PeriodFilter.THIRTY_DAYS to period30dLabel
        ).forEach { (period, label) ->
            val isSelected = selectedPeriod == period
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .clip(itemShape)
                    .background(if (isSelected) colors.selectedControl else Color.Transparent)
                    .selectable(
                        selected = isSelected,
                        onClick = { onPeriodSelected(period) },
                        role = Role.Tab
                    )
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    color = if (isSelected) colors.selectedText else MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 0.2.sp
                )
            }
        }
    }
}

@Composable
private fun InlineStatItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start
) {
    val colors = PhraseEchoColors.current
    Row(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            color = colors.secondaryText,
            letterSpacing = 0.2.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Normal,
            fontSize = 13.5.sp,
            color = colors.primaryText.copy(alpha = 0.88f),
            letterSpacing = 0.1.sp
        )
    }
}

@Composable
private fun StatisticsSection(
    title: String,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            headerTrailing?.invoke()
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun BreakdownMetric(
    value: String,
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Normal,
            fontSize = 11.5.sp,
            color = color,
            letterSpacing = 0.25.sp
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            color = color
        )
    }
}



@Composable
private fun LegendDot(color: Color, label: String, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(18.dp).height(12.dp)) {
            if (dashed) {
                drawLine(
                    color = color,
                    start = Offset(0f, size.height / 2),
                    end = Offset(size.width, size.height / 2),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.5.dp.toPx()))
                )
            } else {
                drawLine(
                    color = color,
                    start = Offset(0f, size.height / 2),
                    end = Offset(size.width, size.height / 2),
                    strokeWidth = 1.2.dp.toPx()
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Normal,
            fontSize = 11.5.sp,
            color = PhraseEchoColors.current.secondaryText,
            letterSpacing = 0.25.sp
        )
    }
}

@Composable
private fun SegmentedBar(values: List<Int>, colors: List<Color>, description: String) {
    val total = values.sum()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.5.dp)
            .clip(CircleShape)
            .background(PhraseEchoColors.current.controlBorder.copy(alpha = 0.15f))
            .semantics { contentDescription = description }
    ) {
        if (total > 0) {
            values.forEachIndexed { index, value ->
                if (value > 0) {
                    Box(
                        Modifier
                            .weight(value.toFloat())
                            .fillMaxHeight()
                            .background(colors[index])
                    )
                }
            }
        }
    }
}
