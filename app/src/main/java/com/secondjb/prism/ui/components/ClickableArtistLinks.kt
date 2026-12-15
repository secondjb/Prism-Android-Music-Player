package com.secondjb.prism.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

/**
 * Renders one or more artist names separated by ", " where each individual artist token is
 * independently clickable and routes to [onArtistClick].
 */
@Composable
fun ClickableArtistLinks(
    artists: List<String>,
    fallbackText: String,
    onArtistClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    underlineLinks: Boolean = false
) {
    val displayArtists = remember(artists, fallbackText) {
        val cleaned = artists.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isNotEmpty()) cleaned else listOf(fallbackText.ifBlank { "Unknown Artist" })
    }

    val linkStyles = remember(color, fontWeight, underlineLinks) {
        TextLinkStyles(
            style = SpanStyle(
                color = color,
                fontWeight = fontWeight,
                textDecoration = if (underlineLinks) androidx.compose.ui.text.style.TextDecoration.Underline else null
            )
        )
    }

    val annotated = remember(displayArtists, color, fontWeight, linkStyles, onArtistClick) {
        buildAnnotatedString {
            displayArtists.forEachIndexed { index, artistName ->
                if (index > 0) {
                    withStyle(SpanStyle(color = color)) {
                        append(", ")
                    }
                }
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "artist_$index",
                        styles = linkStyles,
                        linkInteractionListener = { onArtistClick(artistName) }
                    )
                ) {
                    append(artistName)
                }
            }
        }
    }

    Text(
        text = annotated,
        style = style,
        color = color,
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier
    )
}
