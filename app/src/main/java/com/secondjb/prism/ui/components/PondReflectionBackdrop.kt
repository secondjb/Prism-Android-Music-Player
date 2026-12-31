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
    scrimColor: Color = MaterialTheme.colorScheme.primary.toPondScrimTint(),
    config: PondReflectionConfig = PondReflectionConfig(),
    artworkBitmapOverride: android.graphics.Bitmap? = null
) {
    val context = LocalContext.current
    var loadedBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(artworkBitmapOverride) }

    LaunchedEffect(artworkUri, artworkBitmapOverride) {
        if (artworkBitmapOverride != null) {
            loadedBitmap = artworkBitmapOverride
        } else if (artworkUri == null) {
            loadedBitmap = null
        } else {
            val result = try {
                coil.ImageLoader(context).execute(
                    ImageRequest.Builder(context)
                        .data(artworkUri)
                        .allowHardware(false)
                        .build()
                )
            } catch (e: Exception) {
                null
            }
            val drawable = (result as? coil.request.SuccessResult)?.drawable
            loadedBitmap = androidx.core.graphics.drawable.DrawableKt.toBitmap(drawable!!)
        }
    }

    Crossfade(
        targetState = loadedBitmap,
        animationSpec = tween(durationMillis = 420),
        label = "PondReflectionCrossfade",
        modifier = modifier.fillMaxSize()
    ) { bmp ->
        if (bmp != null) {
            PondReflectionBackground(
                artwork = bmp,
                config = config,
                scrimTint = scrimColor,
                lyricsVisible = isImmersiveLyricsActive,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
            )
        }
    }
}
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
