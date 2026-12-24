package com.gregmking.earnest.feature.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.MagneticSwipeRow
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.SwipeActions
import com.gregmking.earnest.core.ui.rememberMagneticStackState
import com.gregmking.earnest.core.ui.rememberStackRowShape
import com.gregmking.earnest.core.ui.runningTime
import com.gregmking.earnest.playback.clearUpNext
import com.gregmking.earnest.playback.episodeId
import com.gregmking.earnest.playback.moveUpNext
import com.gregmking.earnest.playback.playUpNext
import com.gregmking.earnest.playback.removeUpNext
import com.gregmking.earnest.playback.restoreUpNext
import com.gregmking.earnest.playback.upNext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
private fun rememberUpNext(player: Player): List<MediaItem> {
    var items by remember(player) { mutableStateOf(player.upNext()) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) items = player.upNext()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return items
}

/**
 * What plays after this episode, in order. Tap one to play it now, drag its handle to move it,
 * swipe it away to take it out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpNextSheet(player: Player, onDismiss: () -> Unit) {
    val queue = rememberUpNext(player)
    val haptics = rememberHaptics()
    // The list as shown: follows the player, except mid-drag, when it follows the finger.
    var shown by remember { mutableStateOf(queue) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(queue, dragging) { if (!dragging) shown = queue }
    // What Clear took out, to put back with Undo while the sheet is open.
    var cleared by remember { mutableStateOf(emptyList<MediaItem>()) }
    val listState = rememberLazyListState()
    val stack = rememberMagneticStackState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val a = shown.indexOfFirst { it.mediaId == from.key }
        val b = shown.indexOfFirst { it.mediaId == to.key }
        if (a >= 0 && b >= 0 && a != b) {
            haptics.scrubTick()
            shown = shown.toMutableList().apply { add(b, removeAt(a)) }
            stack.reorderingIndex = b
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.belowStatusBar(), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (shown.isEmpty()) R.string.nothing_up_next else R.string.up_next),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (shown.isNotEmpty()) {
                TextButton(onClick = { haptics.press(); cleared = player.clearUpNext() }) { Text(stringResource(R.string.clear_up_next)) }
            } else if (cleared.isNotEmpty()) {
                TextButton(onClick = { haptics.press(); player.restoreUpNext(cleared); cleared = emptyList() }) { Text(stringResource(R.string.undo)) }
            }
        }
        LazyColumn(state = listState, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            itemsIndexed(shown, key = { _, item -> item.mediaId }) { i, item ->
                val id = item.episodeId ?: return@itemsIndexed
                ReorderableItem(reorder, key = item.mediaId) { lifted ->
                    val lift by animateDpAsState(if (lifted) 8.dp else 0.dp, Motion.fade(), label = "lift")
                    val scale by animateFloatAsState(if (lifted) 1.02f else 1f, Motion.component(), label = "drag-scale")
                    val shape = rememberStackRowShape(stack, i, shown.size)
                    val moveUp = stringResource(R.string.move_up)
                    val moveDown = stringResource(R.string.move_down)
                    val removeLabel = stringResource(R.string.remove_from_up_next)
                    val remove = SwipeActions.remove(AppIcons.RemoveFromQueue) { player.removeUpNext(id) }
                    MagneticSwipeRow(
                        stack = stack,
                        index = i,
                        shape = shape,
                        startAction = remove,
                        endAction = remove,
                        enabled = !lifted,
                        modifier = Modifier.semantics {
                            customActions = listOfNotNull(
                                CustomAccessibilityAction(moveUp) { player.moveUpNext(id, i - 1); true }.takeIf { i > 0 },
                                CustomAccessibilityAction(moveDown) { player.moveUpNext(id, i + 1); true }.takeIf { i < shown.lastIndex },
                                CustomAccessibilityAction(removeLabel) { player.removeUpNext(id); true },
                            )
                        },
                    ) {
                        UpNextRow(
                            item = item,
                            shape = shape,
                            onClick = { haptics.press(); player.playUpNext(id) },
                            modifier = Modifier.padding(bottom = SegmentGap).graphicsLayer { scaleX = scale; scaleY = scale }.shadow(lift.coerceAtLeast(0.dp), shape),
                        ) {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .draggableHandle(
                                        onDragStarted = {
                                            dragging = true
                                            stack.reorderingIndex = i
                                            haptics.threshold()
                                        },
                                        onDragStopped = {
                                            stack.reorderingIndex = -1
                                            player.moveUpNext(id, shown.indexOfFirst { it.mediaId == item.mediaId })
                                            dragging = false
                                            haptics.release()
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                // TalkBack moves rows with their Move up and Move down actions instead.
                                Icon(painterResource(AppIcons.DragHandle), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpNextRow(item: MediaItem, shape: Shape, onClick: () -> Unit, modifier: Modifier = Modifier, handle: @Composable () -> Unit) {
    val metadata = item.mediaMetadata
    val c = MaterialTheme.colorScheme
    Surface(shape = shape, color = c.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(onClick = onClick).heightIn(min = 72.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Artwork(metadata.artworkUri?.toString(), 48.dp)
            Column(Modifier.weight(1f)) {
                Text(metadata.title?.toString().orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(metadata.artist?.toString(), metadata.durationMs?.let { runningTime(it) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            handle()
        }
    }
}
