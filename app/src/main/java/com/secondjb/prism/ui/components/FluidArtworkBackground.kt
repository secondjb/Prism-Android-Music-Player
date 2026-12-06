package com.secondjb.prism.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest

private val AmbientDarkScrimBrush = Brush.verticalGradient(
    colors = listOf(
        Color.Black.copy(alpha = 0.45f),
        Color.Black.copy(alpha = 0.65f),
        Color.Black.copy(alpha = 0.88f)
    )
)

/**
 * Ambient artwork background with soft blur and dynamic darkening scrim.
 */
@Composable
fun FluidArtworkBackground(
    artworkUri: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0E0E12))
    ) {
        Crossfade(
            targetState = artworkUri,
            animationSpec = tween(durationMillis = 400),
            label = "ArtworkBackgroundCrossfade"
        ) { uri ->
            if (uri != null) {
                val request = remember(context, uri) {
                    ImageRequest.Builder(context)
                        .data(uri)
                        .size(128)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(50.dp),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF14141A))
                )
            }
        }

        // Dark gradient scrim overlay ensuring high contrast for foreground controls
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AmbientDarkScrimBrush)
        )
    }
}
