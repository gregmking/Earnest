package com.gregmking.earnest.feature.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class WelcomeViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    /** Null until read, so the welcome never flashes for someone who has seen it. */
    val welcomed: StateFlow<Boolean?> = settings.welcomed.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun done() { viewModelScope.launch { settings.setWelcomed() } }
}

/**
 * The first thing a new install shows: what Earnest is, then two ways in, searching for a show
 * or bringing shows over from another app.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WelcomeScreen(importing: Boolean, onFindShow: () -> Unit, onImport: () -> Unit) {
    val haptics = rememberHaptics()
    Surface(color = MaterialTheme.colorScheme.page, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
            // The shapes take what the words and buttons leave, within reason.
            val art = (maxHeight - 440.dp).coerceIn(180.dp, 420.dp)
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp)) {
                Shapes(Modifier.align(Alignment.CenterHorizontally).size(art * 0.88f, art))
                Text(
                    stringResource(R.string.welcome_title),
                    style = MaterialTheme.typography.displayMedium,
                    modifier = Modifier.padding(top = 16.dp).semantics { heading() },
                )
                Text(
                    stringResource(R.string.welcome_message),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Button(
                    onClick = { haptics.press(); onFindShow() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.padding(top = 32.dp).fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text(stringResource(R.string.find_a_show), style = MaterialTheme.typography.titleMedium)
                }
                FilledTonalButton(
                    onClick = { haptics.press(); onImport() },
                    shapes = ButtonDefaults.shapes(),
                    enabled = !importing,
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    if (importing) LoadingIndicator(Modifier.size(24.dp))
                    else Icon(painterResource(AppIcons.UploadFile), contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (importing) R.string.opml_importing else R.string.welcome_import), style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    stringResource(R.string.welcome_import_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                )
            }
        }
    }
}

/** A large cookie with the podcast mark, and a few smaller shapes around it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Shapes(modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(modifier) {
        val unit = maxHeight / 100
        Box(
            Modifier.align(Alignment.Center).size(unit * 66).clip(MaterialShapes.Cookie12Sided.toShape()).background(c.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(AppIcons.Podcasts), contentDescription = null, tint = c.onPrimaryContainer, modifier = Modifier.size(unit * 26))
        }
        Box(Modifier.align(Alignment.TopEnd).size(unit * 23).clip(MaterialShapes.SoftBurst.toShape()).background(c.tertiaryContainer))
        Box(Modifier.align(Alignment.TopStart).offset(unit * 4, unit * 6).rotate(18f).size(unit * 10).clip(RoundedCornerShape(30)).background(c.primary))
        Box(Modifier.align(Alignment.BottomStart).offset(y = -unit * 6).rotate(-24f).size(unit * 26, unit * 13).clip(CircleShape).background(c.secondaryContainer))
    }
}
