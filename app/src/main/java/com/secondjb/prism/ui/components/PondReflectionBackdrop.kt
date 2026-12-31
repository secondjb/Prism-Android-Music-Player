package com.secondjb.prism.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.secondjb.prism.ui.screens.player.PondReflectionBackground
import com.secondjb.prism.ui.screens.player.PondReflectionConfig
import com.secondjb.prism.ui.screens.player.toPondScrimTint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val POND_MAX_ARTWORK_PX = 1080

/**
 * Full-bleed vertical pond-reflection artwork canvas inspired by ColorOS 17.
 * Decodes [artworkUri] via Coil (bounded to [POND_MAX_ARTWORK_PX] and software bitmap
 * compatible for AGSL BitmapShader) and crossfades smoothly with at most 2 live bitmap slots
 * so rapid track skipping never stacks multiple full-screen shaders in memory.
 */
@Composable
fun PondReflectionBackdrop(
    artworkUri: String?,
    modifier: Modifier = Modifier,
    isImmersiveLyricsActive: Boolean = false,
    scrimColor: Color = Color.Unspecified,
    config: PondReflectionConfig = PondReflectionConfig(),
    artworkBitmapOverride: Bitmap? = null
) {
    val resolvedScrimColor = if (scrimColor != Color.Unspecified) {
        scrimColor
    } else {
        val primary = MaterialTheme.colorScheme.primary
        remember(primary, config.scrimSaturationMultiplier, config.scrimLightness) {
            primary.toPondScrimTint(
                saturationMultiplier = config.scrimSaturationMultiplier,
                lightness = config.scrimLightness
            )
        }
    }

    val context = LocalContext.current
    var currentBitmap by remember { mutableStateOf<Bitmap?>(artworkBitmapOverride) }
    var previousBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val fadeProgress = remember { Animatable(1f) }

    LaunchedEffect(artworkUri, artworkBitmapOverride) {
        val nextBitmap: Bitmap? = when {
            artworkBitmapOverride != null -> artworkBitmapOverride
            artworkUri == null -> null
            else -> {
                val result = try {
                    context.imageLoader.execute(
                        ImageRequest.Builder(context)
                            .data(artworkUri)
                            .size(POND_MAX_ARTWORK_PX)
                            .precision(Precision.INEXACT)
                            .allowHardware(false)
                            .build()
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }
                val drawable = (result as? SuccessResult)?.drawable ?: return@LaunchedEffect
                withContext(Dispatchers.Default) {
                    try {
                        (drawable as? BitmapDrawable)?.bitmap ?: run {
                            val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: POND_MAX_ARTWORK_PX
                            val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: POND_MAX_ARTWORK_PX
                            drawable.toBitmap(width = w, height = h)
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        null
                    }
                } ?: return@LaunchedEffect
            }
        }

        if (nextBitmap !== currentBitmap) {
            previousBitmap = currentBitmap
            currentBitmap = nextBitmap
            fadeProgress.snapTo(0f)
            fadeProgress.animateTo(1f, animationSpec = tween(durationMillis = 420))
            previousBitmap = null
        }
    }

    Box(modifier = modifier.fillMaxSize().background(resolvedScrimColor)) {
        val prev = previousBitmap
        if (prev != null && fadeProgress.value < 0.999f) {
            PondReflectionBackground(
                artwork = prev,
                config = config,
                scrimTint = resolvedScrimColor,
                lyricsVisible = isImmersiveLyricsActive,
                modifier = Modifier.fillMaxSize()
            )
        }
        val curr = currentBitmap
        if (curr != null) {
            PondReflectionBackground(
                artwork = curr,
                config = config,
                scrimTint = resolvedScrimColor,
                lyricsVisible = isImmersiveLyricsActive,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = fadeProgress.value }
            )
        }
    }
}
