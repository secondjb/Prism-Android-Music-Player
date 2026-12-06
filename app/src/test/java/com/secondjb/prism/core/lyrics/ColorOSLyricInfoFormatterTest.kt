package com.secondjb.prism.core.lyrics

import com.secondjb.prism.domain.model.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorOSLyricInfoFormatterTest {

    private val sampleTrack = Track(
        id = "track-42",
        title = "Example Song",
        artist = "Example Artist",
        album = "Example Album",
        durationMs = 180_000L,
        uri = "content://media/external/audio/media/42"
    )

    @Test
    fun `returns null for blank or plain unsynced lyrics`() {
        assertNull(ColorOSLyricInfoFormatter.format(sampleTrack, null, 1L))
        assertNull(ColorOSLyricInfoFormatter.format(sampleTrack, "   ", 1L))
        assertNull(
            ColorOSLyricInfoFormatter.format(
                sampleTrack,
                "Just plain text\nWithout any timestamps",
                1L
            )
        )
    }

    @Test
    fun `formats line-timed LRC without fabricating rawLyric or translation`() {
        val lrc = """
            [00:10.00]First line
            [00:14.50]Second line
        """.trimIndent()

        val payload = ColorOSLyricInfoFormatter.format(sampleTrack, lrc, 5L)
        assertNotNull(payload)
        assertFalse(payload!!.hasTranslation)

        val json = Json.parseToJsonElement(payload.json).jsonObject
        assertEquals("Example Song", json["songName"]?.jsonPrimitive?.content)
        assertEquals("Example Artist", json["artist"]?.jsonPrimitive?.content)
        assertEquals("track-42", json["songId"]?.jsonPrimitive?.content)
        assertEquals(0, json["lyricType"]?.jsonPrimitive?.int)
        assertEquals(5L, json["sessionGeneration"]?.jsonPrimitive?.long)
        assertEquals(false, json["noLyric"]?.jsonPrimitive?.boolean)
        assertTrue(json["lyric"]!!.jsonPrimitive.content.contains("[00:10.000]First line"))
        assertTrue(json["lyric"]!!.jsonPrimitive.content.contains("[00:14.500]Second line"))
        assertFalse(json.containsKey("rawLyric"))
        assertFalse(json.containsKey("translationLyric"))
    }

    @Test
    fun `formats word-timed LRC and inline translation`() {
        val enhancedLrc = """
            [00:10.000]<00:10.000>First <00:10.700>line // 第一行
            [00:14.500]<00:14.500>Second <00:15.200>line // 第二行
        """.trimIndent()

        val payload = ColorOSLyricInfoFormatter.format(sampleTrack, enhancedLrc, 12L)
        assertNotNull(payload)
        assertTrue(payload!!.hasTranslation)

        val json = Json.parseToJsonElement(payload.json).jsonObject
        val lyric = json["lyric"]!!.jsonPrimitive.content
        val rawLyric = json["rawLyric"]!!.jsonPrimitive.content
        val translation = json["translationLyric"]!!.jsonPrimitive.content

        assertTrue(lyric.contains("[00:10.000]First line"))
        assertTrue(rawLyric.contains("[00:10.000]<00:10.000>First <00:10.700>line"))
        assertTrue(translation.contains("[00:10.000]第一行"))
        assertTrue(translation.contains("[00:14.500]第二行"))
    }
}
