@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.gregmking.earnest.feature.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.listItem
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.count
import com.gregmking.earnest.core.ui.formatNumber
import com.gregmking.earnest.core.ui.runningTime
import com.gregmking.earnest.core.ui.segmentShape
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.data.ListenPatterns
import com.gregmking.earnest.data.ListeningSummary
import com.gregmking.earnest.data.StatsPeriod
import com.gregmking.earnest.data.db.ListenTotals
import com.gregmking.earnest.data.db.TopShow
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.WeekFields

/**
 * Your listening: minutes listened, time saved by trimming silence and skipping ads, top shows,
 * when you listen (for week, month, year or all time), and yearly recaps.
 */
@Composable
fun StatsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenShow: (Long) -> Unit,
    onRecap: (Int) -> Unit,
    vm: StatsViewModel = hiltViewModel(),
) {
    val period by vm.period.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    val years by vm.recapYears.collectAsStateWithLifecycle()
    StatsContent(
        period = period,
        summary = summary,
        years = years,
        contentPadding = contentPadding,
        onSelect = vm::select,
        onBack = onBack,
        onOpenShow = onOpenShow,
        onRecap = onRecap,
    )
}

@Composable
internal fun StatsContent(
    period: StatsPeriod,
    summary: ListeningSummary?,
    years: List<Int>,
    contentPadding: PaddingValues,
    onSelect: (StatsPeriod) -> Unit,
    onBack: () -> Unit,
    onOpenShow: (Long) -> Unit,
    onRecap: (Int) -> Unit,
) {
    val haptics = rememberHaptics()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    val page = MaterialTheme.colorScheme.page

    Box(
        Modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.listening), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
                scrollBehavior = scrollBehavior,
            )
            LazyColumn(
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "period", contentType = "period") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        val options = listOf(
                            StatsPeriod.Week to R.string.stats_week,
                            StatsPeriod.Month to R.string.stats_month,
                            StatsPeriod.Year to R.string.stats_year,
                            StatsPeriod.AllTime to R.string.stats_all_time,
                        )
                        options.forEachIndexed { i, (p, label) ->
                            ToggleButton(
                                checked = period == p,
                                onCheckedChange = { if (period != p) { haptics.tick(); onSelect(p) } },
                                shapes = when (i) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                                interactionSource = remember { MutableInteractionSource() },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Text(
                                    stringResource(label),
                                    maxLines = 1,
                                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LocalTextStyle.current.fontSize),
                                )
                            }
                        }
                    }
                }
                years.forEach { year ->
                    item(key = "recap-$year", contentType = "recap") { RecapCard(year) { onRecap(year) } }
                }
                val s = summary
                if (s == null) {
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                    return@LazyColumn
                }
                item(key = "hero", contentType = "hero") {
                    val fade = Motion.fade<Float>()
                    AnimatedContent(
                        s,
                        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                        // Another period fades in; minutes going up as you listen just change.
                        contentKey = { it.range to it.isEmpty },
                        label = "stats-hero",
                    ) { shown ->
                        Hero(shown, showNewShows = period != StatsPeriod.AllTime)
                    }
                }
                if (s.isEmpty) return@LazyColumn

                if (s.totals.savedMs >= 1_000L) {
                    item(key = "saved-title", contentType = "title") { StatsSectionTitle(stringResource(R.string.stats_time_saved)) }
                    item(key = "saved", contentType = "saved") { TimeSavedCard(s.totals) }
                }
                if (s.topShows.isNotEmpty()) {
                    item(key = "shows-title", contentType = "title") { StatsSectionTitle(stringResource(R.string.stats_top)) }
                    itemsIndexed(s.topShows, key = { _, show -> "show-${show.title}" }, contentType = { _, _ -> "row" }) { i, show ->
                        TopShowRow(show, i, s.topShows.size, onOpenShow)
                    }
                }
                item(key = "when-title", contentType = "title") { StatsSectionTitle(stringResource(R.string.when_you_listen)) }
                item(key = "when", contentType = "patterns") { Patterns(s.patterns) }
            }
        }
    }
}

@Composable
private fun Hero(s: ListeningSummary, showNewShows: Boolean) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(24.dp)) {
            if (s.isEmpty) {
                Text(stringResource(R.string.stats_empty), style = MaterialTheme.typography.bodyLarge)
                return@Column
            }
            val minutes = roundedMinutes(s.totals.ms)
            Text(
                formatNumber(minutes),
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
            )
            Text(
                pluralStringResource(R.plurals.minutes_listened, minutes),
                style = MaterialTheme.typography.titleMedium,
            )
            FlowRow(
                Modifier.padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (s.totals.episodes > 0) Fact(count(R.plurals.episode_count, s.totals.episodes))
                if (s.totals.shows > 0) Fact(count(R.plurals.show_count, s.totals.shows))
                if (showNewShows && s.newShows > 0) Fact(count(R.plurals.new_show_count, s.newShows))
                if (s.totals.savedMs >= 60_000L) Fact(stringResource(R.string.stats_saved_pill, runningTime(s.totals.savedMs)))
            }
        }
    }
}

@Composable
private fun Fact(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.6f), shape = RoundedCornerShape(50)) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

@Composable
private fun RecapCard(year: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(MaterialShapes.Sunny.toShape())
                    .background(MaterialTheme.colorScheme.tertiary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(AppIcons.Recap), contentDescription = null, tint = MaterialTheme.colorScheme.onTertiary)
            }
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(stringResource(R.string.recap_title, year), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.recap_card_summary), style = MaterialTheme.typography.bodyMedium)
            }
            Icon(painterResource(AppIcons.ChevronRight), contentDescription = null)
        }
    }
}

@Composable
private fun TimeSavedCard(totals: ListenTotals) {
    val rows = buildList {
        if (totals.trimmedMs > 0L) add(Triple(AppIcons.TrimSilence, R.string.trim_silence, runningTime(totals.trimmedMs)))
        if (totals.adsSkippedMs > 0L) add(Triple(AppIcons.AdOff, R.string.stats_ads_skipped, runningTime(totals.adsSkippedMs)))
    }
    Column(Modifier.padding(horizontal = 12.dp)) {
        rows.forEachIndexed { i, (icon, label, value) ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(i, rows.size),
                colors = segmentedColors(),
                leadingContent = { Icon(painterResource(icon), contentDescription = null) },
                trailingContent = { Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.fillMaxWidth().padding(bottom = SegmentGap),
            ) {
                Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun TopShowRow(show: TopShow, index: Int, total: Int, onOpenShow: (Long) -> Unit) {
    Surface(
        shape = segmentShape(index, total),
        color = MaterialTheme.colorScheme.listItem,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = SegmentGap),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (show.showId != null) Modifier.clickable { onOpenShow(show.showId) } else Modifier)
                .heightIn(min = 68.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                formatNumber(index + 1),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(20.dp),
            )
            Artwork(show.imageUrl, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(show.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (show.episodes > 0) {
                    Text(
                        count(R.plurals.episode_count, show.episodes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(
                runningTime(show.ms),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Patterns(p: ListenPatterns) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val peak = p.peakHour
            val locale = LocalLocale.current.platformLocale
            val peakText = peak?.let { stringResource(R.string.stats_peak_hour, hourLabel(context, it, locale)) }
            if (peakText != null) Text(peakText, style = MaterialTheme.typography.titleMedium)
            ListenBars(
                values = p.byHour,
                highlight = peak,
                labels = remember(context, locale) { hourAxis(context, locale) },
                description = peakText.orEmpty(),
            )
            Text(
                stringResource(R.string.stats_by_weekday),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 12.dp),
            )
            val firstDay = WeekFields.of(locale).firstDayOfWeek
            val days = remember(firstDay) { List(7) { firstDay.plus(it.toLong()) } }
            val values = days.map { p.byWeekday[it.value - 1] }
            val axis = remember(locale) { weekdayAxis(locale) }
            ListenBars(
                values = values,
                highlight = values.indices.maxByOrNull { values[it] }?.takeIf { values[it] > 0 },
                labels = days.map { axis[it.value - 1] },
                description = stringResource(R.string.stats_by_weekday),
                height = 72.dp,
            )
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (p.longestStreak > 0) {
                    Text(
                        pluralStringResource(R.plurals.stats_longest_streak, p.longestStreak, formatNumber(p.longestStreak)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                val busiest = p.busiestDay
                if (busiest != null) {
                    val day = remember(busiest) {
                        busiest.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
                    }
                    Text(
                        stringResource(R.string.stats_busiest_day, day, runningTime(p.busiestDayMs)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 12.dp).semantics { heading() },
    )
}
