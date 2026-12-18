package com.gregmking.earnest.core.motion

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/**
 * Fades out the page you leave, and lets touches through it once it has faded.
 *
 * Going back, Navigation 3 keeps the page you left on top until its transition ends. Faded
 * out but still there, it would take every touch meant for the page underneath. Here the page
 * does its exit fade itself, and once fully faded it clips to nothing, which also takes it
 * out of touch handling, so no page transition ever holds up scrolling or taps.
 *
 * Use this instead of a fadeOut in NavDisplay's transition specs. [predictiveFade] is used for a
 * page leaving under a back swipe, [fade] otherwise.
 */
@Composable
fun <T : Any> rememberExitFadeNavEntryDecorator(
    fade: FiniteAnimationSpec<Float>,
    predictiveFade: FiniteAnimationSpec<Float>,
): NavEntryDecorator<T> = remember(fade, predictiveFade) {
    NavEntryDecorator { entry ->
        val transition = LocalNavAnimatedContentScope.current.transition
        val gesture = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher?.transitionState
        // Chosen once each time the page starts to leave or come back, as NavDisplay chooses its
        // own transition then, and kept until it settles: a swipe's fade must not change spec
        // when the finger lifts and NavDisplay plays out the rest. The gesture state is the
        // dispatcher's, which NavDisplay's own back handler reports to; only NavDisplay moves
        // pages during a swipe. Read once here on purpose, rather than observed.
        @Suppress("StateFlowValueCalledInComposition")
        val spec = remember(transition.targetState) {
            if (gesture?.value is NavigationEventTransitionState.InProgress) predictiveFade else fade
        }
        val alpha by transition.animateFloat(
            transitionSpec = { spec },
            label = "exit-fade",
        ) { if (it == EnterExitState.PostExit) 0f else 1f }
        Box(
            Modifier.graphicsLayer {
                this.alpha = alpha
                if (alpha < 0.01f) {
                    clip = true
                    shape = Nothing
                }
            },
            propagateMinConstraints = true,
        ) { entry.Content() }
    }
}

/** An empty outline: a layer clipped to it draws nothing and takes no touches. */
private val Nothing = GenericShape { _, _ -> }
