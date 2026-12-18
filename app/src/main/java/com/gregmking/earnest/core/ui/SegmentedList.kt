package com.gregmking.earnest.core.ui

import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.design.listItem

/*
 * Grouped lists use Material 3 Expressive's segmented list: SegmentedListItem with
 * ListItemDefaults.segmentedShapes (large outer corners on the group's ends, small ones between
 * items) and ListItemDefaults.SegmentedGap between items.
 */

/** Segmented list item colours on the grouped-list fill, or [container] (sheets). */
@Composable
fun segmentedColors(container: Color = MaterialTheme.colorScheme.listItem): ListItemColors =
    ListItemDefaults.segmentedColors(containerColor = container, disabledContainerColor = container)

/** The resting shape of item [index] of [count], for rows drawn without SegmentedListItem. */
@Composable
fun segmentShape(index: Int, count: Int): Shape = ListItemDefaults.segmentedShapes(index, count).shape

/**
 * The corner radii segmentedShapes gives with the default shape scale (large on a group's ends,
 * extra small between items), for rows that animate between the two.
 */
val SegmentOuterCorner = 16.dp
val SegmentInnerCorner = 4.dp

/** The space below each item of a group. */
val SegmentGap = ListItemDefaults.SegmentedGap
