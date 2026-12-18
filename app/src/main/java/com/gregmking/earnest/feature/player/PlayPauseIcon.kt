package com.gregmking.earnest.feature.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.gregmking.earnest.R
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons

/** Play ⇄ pause: the old glyph shrinks away as the new one pops in with a slight overshoot. */
@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) {
    val pop = Motion.component<Float>()
    val fade = Motion.fade<Float>()
    AnimatedContent(
        targetState = playing,
        transitionSpec = {
            (fadeIn(fade) + scaleIn(pop, initialScale = 0.5f)) togetherWith (fadeOut(fade) + scaleOut(pop, targetScale = 0.5f))
        },
        label = "play-pause",
    ) { isPlaying ->
        Icon(
            painterResource(if (isPlaying) AppIcons.PauseFilled else AppIcons.PlayArrowFilled),
            contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
            modifier = modifier,
        )
    }
}
