package com.secondjb.prism.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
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
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.secondjb.prism.ui.screens.player.PondReflectionBackground
import com.secondjb.prism.ui.screens.player.PondReflectionConfig
import com.secondjb.prism.ui.screens.player.toPondScrimTint

/**
 * Full-bleed vertical pond-reflection artwork canvas inspired by ColorOS 17.
 * Decodes [artworkUri] via Coil (with software bitmap compatibility for AGSL BitmapShader)
 * and delegates rendering to [PondReflectionBackground].
 */
@Composable
fun PondReflectionBackdrop(
    artworkUri: String?,
    modifier: Modifier = Modifier,
    isImmersiveLyricsActive: Boolean = false,
    scrimColor: Color = MaterialTheme.colorScheme.primary.toPondScrimTint(),
    config: PondReflectionConfig = PondReflectionConfig(),
    artworkBitmapOverride: Bitmap? = null
) {
    val context = LocalContext.current
    var loadedBitmap by remember { mutableStateOf<Bitmap?>(artworkBitmapOverride) }

    LaunchedEffect(artworkUri, artworkBitmapOverride) {
        if (artworkBitmapOverride != null) {
            loadedBitmap = artworkBitmapOverride
        } else if (artworkUri == null) {
            loadedBitmap = null
        } else {
            val result = try {
                context.imageLoader.execute(
                    ImageRequest.Builder(context)
                        .data(artworkUri)
                        .allowHardware(false)
                        .build()
                )
            } catch (_: Exception) {
                null
            }
            val drawable = (result as? SuccessResult)?.drawable
            loadedBitmap = drawable?.toBitmap()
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
