package com.gregmking.earnest.feature.welcome

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.EarnestSnackbarHost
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
fun WelcomeScreen(
    importing: Boolean,
    onFindShow: () -> Unit,
    onImport: () -> Unit,
    /** Says why an import didn't work. The app's own messages are underneath. */
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val haptics = rememberHaptics()
    Surface(color = MaterialTheme.colorScheme.page, modifier = Modifier.fillMaxSize()) {
        // Scrolls when the screen is short (landscape, large text), so the buttons are always reachable.
        // At least screen height, so on a normal screen the art still takes up all the spare room.
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val screen = maxHeight
            Column(
                Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = screen)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 28.dp),
            ) {
                // Too short for the art (landscape on a phone): the words and buttons come first.
                if (screen >= MIN_HEIGHT_FOR_ART) WelcomeArt(Modifier.fillMaxWidth().weight(1f)) else Spacer(Modifier.height(24.dp))
                Text(
                    stringResource(R.string.welcome_title),
                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.welcome_message),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp, bottom = 36.dp),
                )
                Button(
                    onClick = { haptics.press(); onFindShow() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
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
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp),
                )
            }
            EarnestSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing))
        }
    }
}

/** Expressive shapes around a slowly turning cookie with the podcast mark. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WelcomeArt(modifier: Modifier) {
    // Read while drawing (graphicsLayer), so the turning redraws the shapes without recomposing.
    val transition = rememberInfiniteTransition(label = "welcome-shapes")
    val spin = transition.animateFloat(
        0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Restart), label = "spin",
    )
    val counterSpin = transition.animateFloat(
        0f, -360f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart), label = "counter-spin",
    )
    val c = MaterialTheme.colorScheme
    Box(modifier) {
        Box(Modifier.align(Alignment.Center).offset(y = 20.dp).size(260.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = spin.value }.background(c.primaryContainer, MaterialShapes.Cookie12Sided.toShape()))
            Icon(painterResource(AppIcons.Podcasts), contentDescription = null, tint = c.onPrimaryContainer, modifier = Modifier.size(96.dp))
        }
        Box(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = 40.dp).size(92.dp).graphicsLayer { rotationZ = counterSpin.value }.background(c.tertiaryContainer, MaterialShapes.Flower.toShape()))
        Box(Modifier.align(Alignment.BottomStart).offset(x = (-6).dp, y = (-8).dp).rotate(-24f).size(104.dp, 52.dp).background(c.secondaryContainer, CircleShape))
        Box(Modifier.align(Alignment.TopStart).offset(x = 12.dp, y = 64.dp).rotate(18f).size(40.dp).background(c.primary, RoundedCornerShape(12.dp)))
    }
}

private val MIN_HEIGHT_FOR_ART = 560.dp
