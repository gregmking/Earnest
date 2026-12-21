@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gregmking.earnest.feature.stats

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.CoverTheme
import com.gregmking.earnest.core.design.rememberCoverSeed
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.FillArtwork
import com.gregmking.earnest.core.ui.formatNumber
import com.gregmking.earnest.core.ui.runningTime
import com.gregmking.earnest.data.ListeningSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The cards of a podcast recap, in order; any card with nothing to show is omitted. */
private enum class RecapCard { Intro, Minutes, TopShow, TopShows, TimeSaved, Clock, Months, Summary }

private fun cardsFor(s: ListeningSummary): List<RecapCard> = buildList {
    add(RecapCard.Intro)
    add(RecapCard.Minutes)
    if (s.topShows.isNotEmpty()) add(RecapCard.TopShow)
    if (s.topShows.size > 1) add(RecapCard.TopShows)
    if (s.totals.savedMs >= 60_000L) add(RecapCard.TimeSaved)
    if (s.patterns.peakHour != null) add(RecapCard.Clock)
    if (s.patterns.peakMonth != null) add(RecapCard.Months)
    add(RecapCard.Summary)
}

/**
 * A year in podcasts, as full-screen story cards: swipe or tap right to advance, tap left to go
 * back. Themed in the colors of the year's top show; the final card can be shared as an image.
 */
@Composable
fun RecapScreen(
    year: Int,
    onClose: () -> Unit,
    onOpenShow: (Long) -> Unit,
    vm: RecapViewModel = hiltViewModel<RecapViewModel, RecapViewModel.Factory>(key = "recap-$year") { it.create(year) },
) {
    val summary by vm.summary.collectAsStateWithLifecycle()
    val s = summary
    val seed = rememberCoverSeed(s?.topShows?.firstOrNull()?.imageUrl)
    CoverTheme(seed = seed) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
            when {
                s == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                s.isEmpty -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    CloseButton(onClose, Modifier.align(Alignment.TopEnd))
                    Text(
                        stringResource(R.string.recap_empty, year),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                }
                else -> RecapPager(year, s, onClose, onOpenShow)
            }
        }
    }
}

@Composable
internal fun RecapPager(
    year: Int,
    s: ListeningSummary,
    onClose: () -> Unit,
    onOpenShow: (Long) -> Unit,
    initialPage: Int = 0,
) {
    val cards = remember(s) { cardsFor(s) }
    val pager = rememberPagerState(initialPage) { cards.size }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val turn = Motion.surface<Float>()
    fun go(by: Int) {
        val target = pager.currentPage + by
        if (target in cards.indices) {
            haptics.tick()
            scope.launch { pager.animateScrollToPage(target, animationSpec = turn) }
        }
    }
    BackHandler(enabled = pager.currentPage > 0) { go(-1) }
    val next = stringResource(R.string.recap_next)
    val previous = stringResource(R.string.recap_previous)
    val position = stringResource(R.string.recap_card_position, pager.currentPage + 1, cards.size)

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Progress(pager.currentPage, cards.size, Modifier.weight(1f).semantics { stateDescription = position })
            CloseButton(onClose)
        }
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(cards.size, rtl) {
                    detectTapGestures { offset ->
                        val back = if (rtl) offset.x > size.width * 2 / 3f else offset.x < size.width / 3f
                        go(if (back) -1 else 1)
                    }
                }
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(next) { go(1); true },
                        CustomAccessibilityAction(previous) { go(-1); true },
                    )
                },
        ) { page ->
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
                when (cards[page]) {
                    RecapCard.Intro -> IntroCard(year)
                    RecapCard.Minutes -> MinutesCard(s)
                    RecapCard.TopShow -> TopShowCard(s, onOpenShow)
                    RecapCard.TopShows -> RankedCard(
                        stringResource(R.string.stats_top),
                        s.topShows.map {
                            it.title to listOfNotNull(
                                pluralStringResource(R.plurals.recap_minutes_short, minutes(it.ms), formatNumber(minutes(it.ms))),
                                it.episodes.takeIf { n -> n > 0 }?.let { n -> pluralStringResource(R.plurals.episode_count, n, formatNumber(n)) },
                            ).joinToString(" · ")
                        },
                    )
                    RecapCard.TimeSaved -> TimeSavedRecapCard(s)
                    RecapCard.Clock -> ClockCard(s)
                    RecapCard.Months -> MonthsCard(s)
                    RecapCard.Summary -> SummaryCard(year, s)
                }
            }
        }
    }
}

@Composable
private fun Progress(current: Int, count: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) { i ->
            val fill by animateFloatAsState(if (i <= current) 1f else 0f, Motion.fade(), label = "recap-progress-$i")
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = fill
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun CloseButton(onClose: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes(), modifier = modifier) {
        Icon(painterResource(AppIcons.Close), contentDescription = stringResource(R.string.recap_close))
    }
}

@Composable
private fun BoxScope.TurningShape(shape: Shape, size: Dp) {
    val turn = rememberInfiniteTransition(label = "recap-turn")
    val angle by turn.animateFloat(0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing)), label = "recap-angle")
    Box(
        Modifier
            .align(Alignment.Center)
            .size(size)
            .graphicsLayer { rotationZ = angle }
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer),
    )
}

@Composable
private fun Eyebrow(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun IntroCard(year: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        TurningShape(MaterialShapes.Cookie12Sided.toShape(), 320.dp)
        Column(Modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                year.toString(),
                style = MaterialTheme.typography.displayLarge.copy(fontSize = MaterialTheme.typography.displayLarge.fontSize * 1.6f),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.recap_intro),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MinutesCard(s: ListeningSummary) {
    val mins = minutes(s.totals.ms)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Eyebrow(stringResource(R.string.recap_you_listened_for))
        Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
            TurningShape(MaterialShapes.Flower.toShape(), 300.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    formatNumber(mins),
                    style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    pluralStringResource(R.plurals.recap_minutes, mins),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        val days = mins / (24 * 60)
        val hours = mins / 60
        val equivalent = when {
            days >= 1 -> pluralStringResource(R.plurals.recap_days_equivalent, days, formatNumber(days))
            hours >= 1 -> pluralStringResource(R.plurals.recap_hours_equivalent, hours, formatNumber(hours))
            else -> null
        }
        if (equivalent != null) {
            Text(equivalent, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun TopShowCard(s: ListeningSummary, onOpenShow: (Long) -> Unit) {
    val top = s.topShows.first()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Eyebrow(stringResource(R.string.recap_top_show))
        FillArtwork(
            url = top.imageUrl,
            shape = MaterialShapes.Cookie9Sided.toShape(),
            modifier = Modifier
                .padding(vertical = 12.dp)
                .size(240.dp)
                .then(if (top.showId != null) Modifier.clickable { onOpenShow(top.showId) } else Modifier),
        )
        BigName(top.title)
        Text(
            listOfNotNull(
                pluralStringResource(R.plurals.recap_minutes_short, minutes(top.ms), formatNumber(minutes(top.ms))),
                top.episodes.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.episode_count, it, formatNumber(it)) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TimeSavedRecapCard(s: ListeningSummary) {
    val savedMins = minutes(s.totals.savedMs)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Eyebrow(stringResource(R.string.recap_time_saved))
        Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
            TurningShape(MaterialShapes.Sunny.toShape(), 280.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    formatNumber(savedMins),
                    style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    pluralStringResource(R.plurals.recap_minutes, savedMins),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        val details = buildList {
            if (s.totals.trimmedMs >= 60_000L) add(stringResource(R.string.recap_saved_trim, runningTime(s.totals.trimmedMs)))
            if (s.totals.adsSkippedMs >= 60_000L) add(stringResource(R.string.recap_saved_ads, runningTime(s.totals.adsSkippedMs)))
        }
        details.forEach { line ->
            Text(line, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun RankedCard(title: String, rows: List<Pair<String, String>>) {
    Column(Modifier.fillMaxWidth().widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Eyebrow(title)
        rows.forEachIndexed { i, (name, detail) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatNumber(i + 1),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.widthIn(min = 48.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ClockCard(s: ListeningSummary) {
    val context = LocalContext.current
    val peak = s.patterns.peakHour ?: return
    val persona = when (peak) {
        in 5..11 -> R.string.recap_clock_early
        in 12..17 -> R.string.recap_clock_afternoon
        in 18..22 -> R.string.recap_clock_evening
        else -> R.string.recap_clock_night
    }
    Column(Modifier.fillMaxWidth().widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(160.dp), contentAlignment = Alignment.Center) {
            TurningShape(MaterialShapes.Sunny.toShape(), 160.dp)
            Icon(painterResource(AppIcons.Headphones), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(56.dp))
        }
        BigName(stringResource(persona))
        val locale = LocalLocale.current.platformLocale
        val peakText = stringResource(R.string.stats_peak_hour, hourLabel(context, peak, locale))
        Text(peakText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ListenBars(
            values = s.patterns.byHour,
            highlight = peak,
            labels = remember(context, locale) { hourAxis(context, locale) },
            description = peakText,
            height = 120.dp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun MonthsCard(s: ListeningSummary) {
    val p = s.patterns
    val peak = p.peakMonth ?: return
    Column(Modifier.fillMaxWidth().widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val locale = LocalLocale.current.platformLocale
        val heading = stringResource(R.string.recap_biggest_month, monthName(peak, locale))
        BigName(heading)
        ListenBars(
            values = p.byMonth,
            highlight = peak - 1,
            labels = remember(locale) { monthAxis(locale) },
            description = heading,
            height = 160.dp,
        )
        if (p.longestStreak > 1) {
            Text(
                pluralStringResource(R.plurals.stats_longest_streak, p.longestStreak, formatNumber(p.longestStreak)),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (s.newShows > 0) {
            Text(pluralStringResource(R.plurals.new_show_count, s.newShows, formatNumber(s.newShows)), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun SummaryCard(year: Int, s: ListeningSummary) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val title = stringResource(R.string.recap_share_title, year)
    Column(
        Modifier.verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(32.dp),
            modifier = Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .aspectRatio(4f / 5f, matchHeightConstraintsFirst = false)
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                val mins = minutes(s.totals.ms)
                Column {
                    Text(formatNumber(mins), style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"))
                    Text(pluralStringResource(R.plurals.minutes_listened, mins), style = MaterialTheme.typography.titleSmall)
                }
                if (s.topShows.isNotEmpty()) {
                    SummaryList(stringResource(R.string.stats_top), s.topShows.map { it.title })
                }
                if (s.totals.savedMs >= 60_000L) {
                    Text(
                        stringResource(R.string.stats_saved_pill, runningTime(s.totals.savedMs)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.labelLarge)
            }
        }
        FilledTonalButton(
            onClick = { scope.launch { shareImage(context, layer, "recap-$year.png", title) } },
            shapes = ButtonDefaults.shapes(),
        ) {
            Icon(painterResource(AppIcons.Share), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.recap_share))
        }
    }
}

@Composable
private fun SummaryList(title: String, names: List<String>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        names.forEachIndexed { i, name ->
            Text(
                "${formatNumber(i + 1)}  $name",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BigName(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineLarge,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

internal fun roundedMinutes(ms: Long): Int =
    if (ms <= 0L) 0 else ((ms + 30_000L) / 60_000L).toInt().coerceAtLeast(1)

private fun minutes(ms: Long): Int = roundedMinutes(ms)

private suspend fun shareImage(context: Context, layer: GraphicsLayer, name: String, title: String) {
    val bitmap = layer.toImageBitmap().asAndroidBitmap()
    val file = withContext(Dispatchers.IO) {
        File(context.cacheDir, "shared").apply { mkdirs() }.resolve(name).also { f ->
            f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newUri(context.contentResolver, title, uri)
    val chooser = Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { context.startActivity(chooser) } catch (_: ActivityNotFoundException) {}
}
