package com.gregmking.earnest.feature.settings

import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.BuildConfig
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.core.design.listItem
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.CheckSwitch
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.SkipIcon
import com.gregmking.earnest.core.ui.formatNumber
import com.gregmking.earnest.core.ui.openSafely
import com.gregmking.earnest.core.ui.segmentShape
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.settings.AdsMode
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.SpeechModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PRIVACY_POLICY_URL = "https://github.com/gregmking/Earnest/blob/main/PRIVACY.md"

/**
 * Space between a row's icon and its title: Material's list item spacing (12 dp), which
 * [SegmentedListItem] uses, so the hand-built Theme row lines up with the others.
 */
private val LeadingGap = 12.dp

/**
 * A new GitHub issue, started with the app version, Android version and phone model, which help
 * with most bug reports. Nothing is sent until the person posts it, and they can edit it first.
 */
private fun feedbackUrl(): String {
    val body = "\n\n---\nEarnest ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}"
    return "https://github.com/gregmking/Earnest/issues/new?body=" + Uri.encode(body)
}

/** Settings: Playback, your shows, Transcripts, Storage, Appearance and About. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLicenses: () -> Unit,
    vm: SettingsViewModel = hiltViewModel(),
) {
    // Your saved settings, already read when the app started: the switches never show defaults first.
    val saved by vm.state.collectAsStateWithLifecycle()
    val installed by vm.installedModels.collectAsStateWithLifecycle()
    val speechSize by vm.speechModelsSize.collectAsStateWithLifecycle()
    val kept by vm.keptAudio.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var confirmClearAudio by rememberSaveable { mutableStateOf(false) }

    val opml = rememberOpmlActions()

    SubScreen(stringResource(R.string.settings), contentPadding, onBack) {
        // Only if the screen opens before the app's first read of the store: rather than defaults, nothing, for a frame.
        val s = saved ?: return@SubScreen
        val keepPlaying = s.keepPlaying
        group(R.string.settings_playback)
        item {
            SkipRow(s.skipBackSeconds, forward = false, onChange = vm::setSkipBackSeconds, index = 0, count = 5)
        }
        item {
            SkipRow(s.skipForwardSeconds, forward = true, onChange = vm::setSkipForwardSeconds, index = 1, count = 5)
        }
        item {
            SettingRow(
                icon = AppIcons.PlaylistPlay, title = stringResource(R.string.keep_playing),
                subtitle = stringResource(R.string.keep_playing_summary), index = 2, count = 5, onClick = null,
                checked = keepPlaying,
                onCheckedChange = { on -> haptics.toggle(on); vm.setKeepPlaying(on) },
            )
        }
        item {
            val nearEnd = s.playedNearEnd
            SettingRow(
                icon = AppIcons.CheckCircle, title = stringResource(R.string.played_near_end),
                subtitle = stringResource(R.string.played_near_end_summary), index = 3, count = 5, onClick = null,
                checked = nearEnd,
                onCheckedChange = { on -> haptics.toggle(on); vm.setPlayedNearEnd(on) },
            )
        }
        item {
            // Found on the phone, from chapters and transcripts; nothing about what you hear leaves it.
            val modes = listOf(AdsMode.Off to R.string.ads_off, AdsMode.Button to R.string.ads_button, AdsMode.Auto to R.string.ads_auto)
            OptionsRow(
                icon = { Icon(painterResource(AppIcons.AdOff), contentDescription = null) },
                title = stringResource(R.string.ads_setting),
                subtitle = stringResource(R.string.ads_summary),
                options = modes.map { (_, label) -> stringResource(label) },
                selected = modes.indexOfFirst { it.first == s.ads },
                onSelect = { vm.setAds(modes[it].first) },
                index = 4, count = 5,
            )
        }

        group(R.string.settings_your_shows)
        item {
            SettingRow(
                icon = AppIcons.UploadFile, title = stringResource(R.string.import_opml),
                subtitle = stringResource(if (opml.importing) R.string.opml_importing else R.string.import_opml_summary),
                index = 0, count = 3, onClick = opml.import.takeIf { !opml.importing },
            )
        }
        item {
            SettingRow(
                icon = AppIcons.Download, title = stringResource(R.string.export_opml),
                subtitle = stringResource(R.string.export_opml_summary), index = 1, count = 3, onClick = opml.export,
            )
        }
        item {
            val ask = s.askBeforeLinks
            SettingRow(
                icon = AppIcons.Shield, title = stringResource(R.string.ask_before_links),
                subtitle = stringResource(R.string.ask_before_links_summary), index = 2, count = 3, onClick = null,
                checked = ask,
                onCheckedChange = { on -> haptics.toggle(on); vm.setAskBeforeLinks(on) },
            )
        }

        group(R.string.settings_downloads)
        item {
            SettingRow(
                icon = AppIcons.Download, title = stringResource(R.string.auto_download),
                subtitle = stringResource(R.string.auto_download_summary), index = 0, count = 3, onClick = null,
                checked = s.autoDownload,
                onCheckedChange = { on -> haptics.toggle(on); vm.setAutoDownload(on) },
            )
        }
        item {
            SettingRow(
                icon = AppIcons.Wifi, title = stringResource(R.string.download_wifi_only),
                subtitle = stringResource(R.string.download_wifi_only_summary), index = 1, count = 3, onClick = null,
                checked = s.downloadOnWifiOnly,
                onCheckedChange = { on -> haptics.toggle(on); vm.setDownloadOnWifiOnly(on) },
            )
        }
        item {
            SettingRow(
                icon = AppIcons.DeleteSweep, title = stringResource(R.string.remove_played_downloads),
                subtitle = stringResource(R.string.remove_played_downloads_summary), index = 2, count = 3, onClick = null,
                checked = s.removePlayedDownloads,
                onCheckedChange = { on -> haptics.toggle(on); vm.setRemovePlayedDownloads(on) },
            )
        }

        group(R.string.settings_transcripts)
        item {
            val models = listOf(SpeechModel.Standard to R.string.speech_model_standard, SpeechModel.Small to R.string.speech_model_small)
            val chosen = s.speechModel
            val size = Formatter.formatShortFileSize(context, chosen.downloadBytes)
            OptionsRow(
                icon = { Icon(painterResource(AppIcons.Transcribe), contentDescription = null) },
                title = stringResource(R.string.speech_model),
                options = models.map { (_, label) -> stringResource(label) },
                selected = models.indexOfFirst { it.first == chosen },
                onSelect = { vm.setSpeechModel(models[it].first) },
                index = 0, count = 1,
                subtitle = stringResource(if (chosen in installed) R.string.speech_model_summary_ready else R.string.speech_model_summary_not_ready, size),
            )
        }

        group(R.string.settings_storage)
        item {
            val rows = if (installed.isEmpty()) 1 else 2
            Column {
                SettingRow(
                    icon = AppIcons.Download, title = stringResource(R.string.kept_audio),
                    subtitle = if (kept > 0) stringResource(R.string.kept_audio_summary, Formatter.formatShortFileSize(context, kept)) else stringResource(R.string.kept_audio_none),
                    index = 0, count = rows, onClick = { confirmClearAudio = true }.takeIf { kept > 0 },
                )
                if (installed.isNotEmpty()) SettingRow(
                    icon = AppIcons.Delete, title = stringResource(R.string.remove_speech_model),
                    subtitle = speechSize.takeIf { it > 0 }?.let {
                        stringResource(R.string.remove_speech_model_summary, Formatter.formatShortFileSize(context, it))
                    },
                    index = 1, count = rows, onClick = vm::removeSpeechModels,
                )
            }
        }

        group(R.string.settings_appearance)
        item {
            val modes = listOf(ThemeMode.Light to R.string.theme_light, ThemeMode.Dark to R.string.theme_dark, ThemeMode.System to R.string.theme_system)
            OptionsRow(
                icon = { Icon(painterResource(AppIcons.Contrast), contentDescription = null) },
                title = stringResource(R.string.theme),
                options = modes.map { (_, label) -> stringResource(label) },
                selected = modes.indexOfFirst { it.first == s.themeMode },
                onSelect = { vm.setThemeMode(modes[it].first) },
                index = 0, count = 2,
            )
        }
        item {
            val match = s.matchCoverBrightness
            SettingRow(
                icon = AppIcons.Palette, title = stringResource(R.string.match_cover_brightness),
                subtitle = stringResource(R.string.match_cover_brightness_summary), index = 1, count = 2, onClick = null,
                checked = match,
                onCheckedChange = { on -> haptics.toggle(on); vm.setMatchCoverBrightness(on) },
            )
        }

        group(R.string.listening)
        item {
            val stats by vm.listening.collectAsStateWithLifecycle(null)
            stats?.let { summary ->
                androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text(stringResource(R.string.listened, com.gregmking.earnest.core.ui.clockTime(summary.time)),
                            style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.stats_trim, com.gregmking.earnest.core.ui.clockTime(summary.trimmed)))
                        Text(stringResource(R.string.stats_ads, com.gregmking.earnest.core.ui.clockTime(summary.ads)))
                        if (summary.top.isNotEmpty()) {
                            Text(stringResource(R.string.stats_top), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                            summary.top.forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
        group(R.string.settings_about)
        item { SettingRow(icon = AppIcons.Info, title = stringResource(R.string.version), subtitle = BuildConfig.VERSION_NAME, index = 0, count = 4, onClick = null) }
        item {
            val uriHandler = LocalUriHandler.current
            SettingRow(
                icon = AppIcons.Feedback, title = stringResource(R.string.send_feedback), subtitle = stringResource(R.string.send_feedback_summary),
                index = 1, count = 4, onClick = { uriHandler.openSafely(feedbackUrl()) },
                trailing = { Icon(painterResource(AppIcons.OpenInNew), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
        }
        item {
            val uriHandler = LocalUriHandler.current
            SettingRow(
                icon = AppIcons.Privacy, title = stringResource(R.string.privacy_policy), subtitle = null,
                index = 2, count = 4, onClick = { uriHandler.openSafely(PRIVACY_POLICY_URL) },
                trailing = { Icon(painterResource(AppIcons.OpenInNew), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
        }
        item {
            SettingRow(
                icon = AppIcons.Description, title = stringResource(R.string.licenses), subtitle = null,
                index = 3, count = 4, onClick = onLicenses,
                trailing = { Icon(painterResource(AppIcons.ChevronRight), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
        }
    }
    if (confirmClearAudio) AlertDialog(
        onDismissRequest = { confirmClearAudio = false },
        title = { Text(stringResource(R.string.clear_downloads_title)) },
        text = { Text(stringResource(R.string.clear_downloads_message)) },
        confirmButton = { TextButton(onClick = { confirmClearAudio = false; vm.clearKeptAudio() }) { Text(stringResource(R.string.clear_downloads)) } },
        dismissButton = { TextButton(onClick = { confirmClearAudio = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** How far one of the skip buttons goes. */
@Composable
internal fun SkipRow(seconds: Int, forward: Boolean, onChange: (Int) -> Unit, index: Int, count: Int) {
    val choices = SettingsRepository.SKIP_SECONDS
    OptionsRow(
        icon = { SkipIcon(seconds, forward, contentDescription = null) },
        title = stringResource(if (forward) R.string.skip_forward_setting else R.string.skip_back_setting),
        subtitle = pluralStringResource(R.plurals.seconds, seconds, seconds),
        options = choices.map { formatNumber(it) },
        descriptions = choices.map { pluralStringResource(R.plurals.seconds, it, it) },
        selected = choices.indexOf(seconds),
        onSelect = { onChange(choices[it]) },
        index = index, count = count,
    )
}

/**
 * A setting with a few choices, side by side under its title as a connected button group: the
 * chosen one morphs to a full pill and the pressed one widens slightly.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OptionsRow(
    icon: @Composable () -> Unit,
    title: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    index: Int,
    count: Int,
    subtitle: String? = null,
    /** What TalkBack reads for each option, where its label alone isn't enough ("10"). */
    descriptions: List<String>? = null,
) {
    val haptics = rememberHaptics()
    Surface(shape = segmentShape(index, count), color = MaterialTheme.colorScheme.listItem, modifier = Modifier.fillMaxWidth().padding(bottom = SegmentGap)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LeadingGap)) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { icon() }
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                val sources = remember { List(options.size) { MutableInteractionSource() } }
                val pressed = sources.map { it.collectIsPressedAsState().value }
                val anyPressed = pressed.any { it }
                options.forEachIndexed { i, label ->
                    val weight by animateFloatAsState(
                        1f + when { pressed[i] -> 0.08f; anyPressed -> -0.04f; else -> 0f },
                        Motion.component(),
                        label = "option-weight",
                    )
                    ToggleButton(
                        checked = i == selected,
                        onCheckedChange = { if (i != selected) { haptics.tick(); onSelect(i) } },
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        interactionSource = sources[i],
                        // Unselected options sit on a tonal track so the group reads as one control.
                        colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(weight).heightIn(min = 48.dp),
                    ) {
                        // Shrinks just enough to stay on one line at large text sizes.
                        Text(
                            label,
                            maxLines = 1,
                            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LocalTextStyle.current.fontSize),
                            modifier = descriptions?.get(i)?.let { d -> Modifier.semantics { contentDescription = d } } ?: Modifier,
                        )
                    }
                }
            }
        }
    }
}

/** A license whose full text ships with the app. */
private enum class License(val title: String, @param:RawRes val text: Int) {
    Apache("Apache License 2.0", R.raw.license_apache_2_0),
    Ofl("SIL Open Font License 1.1 (Google Sans Flex)", R.raw.license_ofl_google_sans_flex),
    Mit("MIT License (MaterialKolor)", R.raw.license_mit_materialkolor),
}

/** Everything bundled in the app, and its license. */
private val Libraries = listOf(
    "Android Jetpack: Compose, Material 3, Navigation 3, Lifecycle, DataStore, Room, WorkManager" to "Apache License 2.0",
    "AndroidX Media3 (ExoPlayer, MediaSession)" to "Apache License 2.0",
    "MaterialKolor" to "MIT License; based on Material Color Utilities, Apache License 2.0",
    "Guava" to "Apache License 2.0",
    "OkHttp and Okio" to "Apache License 2.0",
    "Coil" to "Apache License 2.0",
    "Reorderable" to "Apache License 2.0",
    "sherpa-onnx and ONNX Runtime" to "Apache License 2.0; ONNX Runtime, MIT License",
    "Moonshine speech models (downloaded when first used)" to "MIT License",
    "Silero VAD" to "MIT License",
    "Apache Commons Compress" to "Apache License 2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache License 2.0",
    "Dagger and Hilt" to "Apache License 2.0",
    "Material Symbols" to "Apache License 2.0",
    "Google Sans Flex" to "SIL Open Font License 1.1",
)

/** Settings › Open-source licenses: what's bundled, then each license's full text. */
@Composable
fun LicensesScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<License?>(null) }
    SubScreen(stringResource(R.string.licenses), contentPadding, onBack) {
        itemsIndexed(Libraries) { i, (name, license) ->
            SettingRow(icon = null, title = name, subtitle = license, index = i, count = Libraries.size, onClick = null)
        }
        group(R.string.license_texts)
        License.entries.forEachIndexed { i, license ->
            item(key = license.name) {
                val expanded = open == license
                val rotation by animateFloatAsState(if (expanded) 180f else 0f, Motion.component(), label = "license-chevron")
                SettingRow(
                    icon = null, title = license.title, subtitle = null,
                    index = i, count = License.entries.size,
                    onClick = { open = if (expanded) null else license },
                    trailing = {
                        Icon(
                            painterResource(AppIcons.KeyboardArrowDown),
                            contentDescription = stringResource(if (expanded) R.string.hide else R.string.show),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.rotate(rotation),
                        )
                    },
                )
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(Motion.surface()) + fadeIn(Motion.fade()),
                    exit = shrinkVertically(Motion.surface()) + fadeOut(Motion.fade()),
                ) {
                    LicenseText(license)
                }
            }
        }
    }
}

@Composable
private fun LicenseText(license: License) {
    val resources = LocalResources.current
    val text by produceState("", license) {
        value = withContext(Dispatchers.IO) {
            // The files wrap lines at 80 columns; rewrap each paragraph to the screen instead.
            resources.openRawResource(license.text).bufferedReader().use { it.readText() }
                .split(Regex("\\n\\s*\\n"))
                .joinToString("\n\n") { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.trim() }
        }
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
    )
}

/**
 * A settings page: a large flexible top app bar whose title collapses into the bar as the list
 * scrolls, the way the system Settings pages do.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SubScreen(title: String, contentPadding: PaddingValues, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val page = MaterialTheme.colorScheme.page
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Keep rows to a comfortable reading width on landscape phones and tablets.
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
            LargeFlexibleTopAppBar(
                title = { Text(title, modifier = Modifier.semantics { heading() }) },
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
                // Clears the mini player and the system navigation, which rows scroll behind.
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                content()
            }
        }
    }
}

private fun LazyListScope.group(@StringRes label: Int) = item {
    Text(
        stringResource(label),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp).semantics { heading() },
    )
}

/**
 * Settings row: icon, title, subtitle, optional trailing control. With [checked]
 * the whole row is one switch (TalkBack reads it once, as a switch) and [onCheckedChange] runs.
 */
@Composable
private fun SettingRow(
    icon: Int?,
    title: String,
    subtitle: String?,
    index: Int,
    count: Int,
    onClick: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
    checked: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {},
) {
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    val colors = segmentedColors()
    val modifier = Modifier.fillMaxWidth().padding(bottom = SegmentGap)
    // No tint: the list item's leading slot gives icons Material's default, onSurfaceVariant.
    val leading: (@Composable () -> Unit)? = icon?.let { { Icon(painterResource(it), contentDescription = null) } }
    val supporting: (@Composable () -> Unit)? = subtitle?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } }
    val headline: @Composable () -> Unit = { Text(title, style = MaterialTheme.typography.titleMedium) }
    when {
        checked != null -> SegmentedListItem(
            onClick = { onCheckedChange(!checked) },
            shapes = shapes,
            colors = colors,
            modifier = modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
            },
            leadingContent = leading,
            supportingContent = supporting,
            trailingContent = { CheckSwitch(checked, null) },
            content = headline,
        )
        onClick != null -> SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            colors = colors,
            modifier = modifier,
            leadingContent = leading,
            supportingContent = supporting,
            trailingContent = trailing,
            content = headline,
        )
        else -> SegmentedListItem(
            shapes = shapes,
            colors = colors,
            modifier = modifier,
            leadingContent = leading,
            supportingContent = supporting,
            trailingContent = trailing,
            content = headline,
        )
    }
}
