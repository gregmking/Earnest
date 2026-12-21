package com.gregmking.earnest.feature.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.media3.cast.Cast
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.gregmking.earnest.R
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import kotlin.math.roundToInt

/**
 * Where audio is going ("Pixel Buds Pro 2", "This phone"). Tap opens Android's output switcher.
 * It takes at most half the width it's offered, so a long device name is cut short rather than
 * crowding out what sits beside it (the volume slider); the switcher shows the whole name.
 */
@OptIn(UnstableApi::class)
@Composable
fun OutputChip(player: Player? = null, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var output by remember { mutableStateOf(currentOutput(context, player)) }
    DisposableEffect(context, player) {
        val audio = context.getSystemService(AudioManager::class.java)
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { output = currentOutput(context, player) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { output = currentOutput(context, player) }
        }
        audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        val playerListener = object : Player.Listener {
            override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) { output = currentOutput(context, player) }
        }
        player?.addListener(playerListener)
        output = currentOutput(context, player)
        onDispose {
            audio.unregisterAudioDeviceCallback(callback)
            player?.removeListener(playerListener)
        }
    }
    // The switcher is a system dialog; pick up its choice when we come back.
    LifecycleResumeEffect(player) {
        output = currentOutput(context, player)
        onPauseOrDispose { }
    }
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 12.dp else 20.dp, Motion.component(), label = "output-corner")
    Surface(
        onClick = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                MediaRouter2.getInstance(context).showSystemOutputSwitcher()
            } else {
                // Android 13 has no public output-switcher API; open the system volume panel instead.
                @Suppress("DEPRECATION")
                try { context.startActivity(Intent(Settings.Panel.ACTION_VOLUME)) } catch (_: ActivityNotFoundException) {}
            }
        },
        shape = RoundedCornerShape(corner),
        // Filled tonal normally; accented primaryContainer while actively casting.
        color = if (output.casting) c.primaryContainer else c.secondaryContainer,
        contentColor = if (output.casting) c.onPrimaryContainer else c.onSecondaryContainer,
        interactionSource = source,
        modifier = modifier
            .layout { measurable, constraints ->
                val most = if (constraints.hasBoundedWidth) (constraints.maxWidth * MAX_SHARE).roundToInt() else constraints.maxWidth
                val placeable = measurable.measure(constraints.copy(minWidth = minOf(constraints.minWidth, most), maxWidth = most))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .height(40.dp)
            .animateContentSize(Motion.component()),
    ) {
        Row(
            Modifier.padding(PaddingValues(start = 12.dp, end = 16.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val icon = when {
                output.casting -> AppIcons.CastConnected
                output.headphones -> AppIcons.Headphones
                else -> AppIcons.MobileSpeaker
            }
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(output.productName ?: stringResource(output.fallback), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val MAX_SHARE = 0.5f

/** A device's own name, or [fallback] for one without. */
private data class Output(val productName: String?, @param:StringRes val fallback: Int, val headphones: Boolean, val casting: Boolean = false)

@OptIn(UnstableApi::class)
private fun currentOutput(context: Context, player: Player?): Output {
    if (player?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
        val castName = runCatching {
            Cast.getSingletonInstance(context).currentCastSession?.castDevice?.friendlyName
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return Output(castName, R.string.output_casting, headphones = false, casting = true)
    }
    val audio = context.getSystemService(AudioManager::class.java)
    val music = PlatformAudioAttributes.Builder().setUsage(PlatformAudioAttributes.USAGE_MEDIA).build()
    val device = audio.getAudioDevicesForAttributes(music).firstOrNull() ?: return Output(null, R.string.output_this_phone, false)
    return when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> Output(null, R.string.output_this_phone, false)
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET ->
            Output(outputName(device.productName), R.string.output_headphones, true)
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID ->
            Output(outputName(device.productName), R.string.output_bluetooth, true)
        else -> Output(outputName(device.productName), R.string.output_speaker, false)
    }
}

/**
 * A device's name to show, without the "USB-Audio - " that Android puts before a USB device's
 * own ("USB-Audio - USB-C to 3.5mm Headphone Jack Adapter"). Null for a device without one.
 */
internal fun outputName(productName: CharSequence?): String? =
    productName?.toString()?.removePrefix(USB_PREFIX)?.trim()?.takeIf { it.isNotEmpty() }

private const val USB_PREFIX = "USB-Audio - "
