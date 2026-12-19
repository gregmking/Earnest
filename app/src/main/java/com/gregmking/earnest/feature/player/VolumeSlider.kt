package com.gregmking.earnest.feature.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import kotlin.math.roundToInt

/**
 * The phone's media volume, the same one the volume keys change, and it follows them while
 * shown. A light tick per volume step while dragging, like the seek bar.
 */
@Composable
fun VolumeSlider(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val min = remember(audio) { audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) }
    val max = remember(audio) { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    var volume by remember(audio) { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    DisposableEffect(context, audio) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(VOLUME_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    if (max <= min) return

    val haptics = rememberHaptics()
    var dragging by remember { mutableStateOf<Float?>(null) }
    // Critically damped so pressing hardware Volume Down to mute never bounces off zero.
    val animatedVolume by animateFloatAsState(volume.toFloat(), Motion.fade(), label = "volume")
    val volumeIcon = when {
        volume <= min -> AppIcons.VolumeOff
        (volume - min).toFloat() / (max - min) >= 0.5f -> AppIcons.VolumeUp
        else -> AppIcons.VolumeDown
    }
    val pop = Motion.component<Float>()
    val fade = Motion.fade<Float>()
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AnimatedContent(
            targetState = volumeIcon,
            transitionSpec = {
                (fadeIn(fade) + scaleIn(pop, initialScale = 0.7f)) togetherWith (fadeOut(fade) + scaleOut(pop, targetScale = 0.7f))
            },
            label = "volume-icon",
        ) { icon ->
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        val label = stringResource(R.string.volume)
        // Kept in step with the volume here; the slider reports drags through onValueChange.
        val state = remember(min, max) { SliderState(trackRange = min.toFloat()..max.toFloat()) }
        state.value = (dragging ?: animatedVolume).coerceIn(min.toFloat(), max.toFloat())
        Slider(
            state = state,
            onValueChange = { value ->
                dragging = value
                val step = value.roundToInt()
                if (step != volume) {
                    haptics.scrubTick()
                    volume = step
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
                }
            },
            onValueChangeFinished = { dragging = null; haptics.release() },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
        )
    }
}

/** The system's (long-standing, unlisted) broadcast for stream volume changes. */
private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
