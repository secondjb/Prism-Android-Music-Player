package com.secondjb.prism.ui.components

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/**
 * Full-bleed vertical pond-reflection artwork canvas inspired by OnePlus / OxygenOS.
 * Renders the crisp 1:1 album artwork edge-to-edge in the upper-middle zone with
 * vertically flipped, softly blurred reflections touching its top and bottom edges seamlessly.
 */
@Composable
fun PondReflectionBackdrop(
    artworkUri: String?,
    modifier: Modifier = Modifier,
    isImmersiveLyricsActive: Boolean = false,
    scrimColor: Color = Color(0xFF0A0A0E)
) {
    val context = LocalContext.current

    val immersiveScrimAlpha by animateFloatAsState(
        targetValue = if (isImmersiveLyricsActive) 0.62f else 0f,
        animationSpec = tween(durationMillis = 320),
        label = "PondImmersiveScrimAlpha"
    )
    val mainBlurRadius by animateDpAsState(
        targetValue = if (isImmersiveLyricsActive) 18.dp else 0.dp,
        animationSpec = tween(durationMillis = 320),
        label = "PondMainBlur"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(scrimColor)
    ) {
        val screenW = maxWidth
        val screenH = maxHeight
        val artSize = screenW
        val topOffset = ((screenH * 0.14f)).coerceAtMost((screenH - artSize).coerceAtLeast(0.dp) * 0.42f)
        val topReflectionHeight = topOffset
        val bottomReflectionStart = topOffset + artSize
        val bottomReflectionHeight = (screenH - bottomReflectionStart).coerceAtLeast(0.dp)

        Crossfade(
            targetState = artworkUri,
            animationSpec = tween(durationMillis = 420),
            label = "PondReflectionCrossfade",
            modifier = Modifier.fillMaxSize()
        ) { uri ->
            Box(modifier = Modifier.fillMaxSize()) {
                if (uri != null) {
                    val sharpRequest = remember(context, uri) {
                        ImageRequest.Builder(context)
                            .data(uri)
                            .crossfade(true)
                            .build()
                    }
                    val reflectionRequest = remember(context, uri) {
                        ImageRequest.Builder(context)
                            .data(uri)
                            .size(512)
                            .crossfade(true)
                            .build()
                    }

                    // Top vertical pond reflection (0dp gap above main artwork)
                    if (topReflectionHeight > 0.dp) {
                        val topBlurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Modifier.blur(22.dp)
                        } else {
                            Modifier
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(topReflectionHeight)
                                .align(Alignment.TopCenter)
                        ) {
                            AsyncImage(
                                model = reflectionRequest,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.BottomCenter,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { scaleY = -1f }
                                    .then(topBlurMod)
                            )
                            // Subtle top fade so status bar & header stay crisp
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                scrimColor.copy(alpha = 0.72f),
                                                scrimColor.copy(alpha = 0.32f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }
                    }

                    // Crisp edge-to-edge full-bleed 1:1 album artwork
                    val mainBlurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && mainBlurRadius > 0.dp) {
                        Modifier.blur(mainBlurRadius)
                    } else {
                        Modifier
                    }
                    Box(
                        modifier = Modifier
                            .offset(y = topOffset)
                            .size(artSize)
                            .align(Alignment.TopCenter)
                    ) {
                        AsyncImage(
                            model = sharpRequest,
                            contentDescription = "Album Art",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(mainBlurMod)
                        )
                        // Subtle bottom edge feather so there is zero visible seam into the reflection
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            scrimColor.copy(alpha = 0.14f)
                                        )
                                    )
                                )
                        )
                    }

                    // Bottom vertical pond reflection (0dp gap below main artwork)
                    if (bottomReflectionHeight > 0.dp) {
                        val bottomBlurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Modifier.blur(22.dp)
                        } else {
                            Modifier
                        }
                        Box(
                            modifier = Modifier
                                .offset(y = bottomReflectionStart)
                                .fillMaxWidth()
                                .height(bottomReflectionHeight)
                                .align(Alignment.TopCenter)
                        ) {
                            AsyncImage(
                                model = reflectionRequest,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { scaleY = -1f }
                                    .then(bottomBlurMod)
                            )
                            // Rich vertical dark scrim for effortless white text & control legibility
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colorStops = arrayOf(
                                                0.0f to Color.Transparent,
                                                0.28f to scrimColor.copy(alpha = 0.55f),
                                                0.72f to scrimColor.copy(alpha = 0.78f),
                                                1.0f to scrimColor.copy(alpha = 0.88f)
                                            )
                                        )
                                    )
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF14141A))
                    )
                }
            }
        }

        // Smooth translucent overlay when Immersive Lyrics mode is active
        if (immersiveScrimAlpha > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = immersiveScrimAlpha))
            )
        }
    }
}
