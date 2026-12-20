package com.gregmking.earnest.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter

/** The corner radius artwork uses at [size]: rounder for bigger art, as in Refrain. */
fun artCorner(size: Dp): Dp = when {
    size < 52.dp -> 10.dp
    size < 96.dp -> 12.dp
    size < 160.dp -> 20.dp
    else -> 28.dp
}

/**
 * A show's or episode's square artwork, loaded from the web and cached. While it loads, or when
 * there's none, [fallbackUrl] (such as the episode's cover while chapter art loads) or a tonal
 * tile with the podcasts symbol stands in.
 */
@Composable
fun Artwork(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(artCorner(size)),
    fallbackUrl: String? = null,
) {
    Box(modifier.size(size).clip(shape)) {
        if (url == null) {
            ArtPlaceholder(size)
        } else {
            ArtImage(url) { FallbackArtwork(fallbackUrl, url, size) }
        }
    }
}

@Composable
private fun FallbackArtwork(fallbackUrl: String?, primaryUrl: String, size: Dp) {
    if (fallbackUrl != null && fallbackUrl != primaryUrl) {
        ArtImage(fallbackUrl) { ArtPlaceholder(size) }
    } else {
        ArtPlaceholder(size)
    }
}

/** Artwork that fills its width, for grids. */
@Composable
fun FillArtwork(url: String?, shape: Shape, modifier: Modifier = Modifier) {
    Box(modifier.clip(shape)) {
        if (url == null) {
            ArtPlaceholder(48.dp)
        } else {
            ArtImage(url) { ArtPlaceholder(48.dp) }
        }
    }
}

/**
 * The picture at [url], with [standIn] shown beneath it until it has loaded (and in its place if
 * it can't be). A plain AsyncImage rather than SubcomposeAsyncImage: subcomposition for every
 * picture costs a lot in scrolling lists, which is where most artwork is.
 */
@Composable
private fun ArtImage(url: String, standIn: @Composable () -> Unit) {
    var loaded by remember(url) { mutableStateOf(false) }
    if (!loaded) standIn()
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        onState = { loaded = it is AsyncImagePainter.State.Success },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun ArtPlaceholder(size: Dp) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(AppIcons.Podcasts),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size((size * 0.4f).coerceIn(18.dp, 48.dp)),
        )
    }
}
