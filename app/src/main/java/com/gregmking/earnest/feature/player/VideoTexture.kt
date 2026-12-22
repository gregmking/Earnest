package com.gregmking.earnest.feature.player

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player

/**
 * [player]'s picture in a TextureView, which clips and animates with the page around it.
 *
 * Media3's own PlayerSurface has the MediaController make a Surface for the view, and the controller
 * drops it without releasing it. Here the Surface is ours, so it's released with its view.
 */
@Composable
internal fun VideoTexture(player: Player, modifier: Modifier = Modifier) {
    val output = remember { VideoOutput() }
    AndroidView(
        factory = { context -> TextureView(context).apply { surfaceTextureListener = output } },
        modifier = modifier,
        update = { output.player = player },
    )
}

/** Gives [player] a Surface for as long as its TextureView has somewhere to draw. */
internal class VideoOutput : TextureView.SurfaceTextureListener {
    private var surface: Surface? = null

    var player: Player? = null
        set(value) {
            if (field === value) return
            surface?.let { field?.clearVideoSurface(it) }
            field = value
            surface?.let { value?.setVideoSurface(it) }
        }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture).also { player?.setVideoSurface(it) }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        surface?.let {
            // Does nothing if the player has already moved to another surface.
            player?.clearVideoSurface(it)
            it.release()
        }
        surface = null
        return true
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
