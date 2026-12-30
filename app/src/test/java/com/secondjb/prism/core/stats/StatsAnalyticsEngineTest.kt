package com.secondjb.prism.core.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StatsAnalyticsEngineTest {

    @Test
    fun `computeAggregatedStatsFromEvents computes empty defaults`() {
        val result = computeAggregatedStatsFromEvents(emptyList(), zoneId = ZoneOffset.UTC)
        assertEquals(0, result.totalTracksPlayed)
        assertEquals(0L, result.totalListeningSeconds)
        assertEquals(24, result.listeningHabitsHours.size)
        assertEquals(24, result.listeningMinutesByHour.size)
        assertEquals(0, result.uniqueDaysStreamed)
        assertEquals(0, result.uniqueTracksCount)
        assertEquals(0, result.uniqueAlbumsCount)
        assertEquals(0, result.uniqueArtistsCount)
        assertEquals(0.0, result.avgStreamsPerDay, 0.0001)
        assertEquals(0.0, result.avgMinutesPerDay, 0.0001)
        assertTrue(result.dailySeries.isEmpty())
    }

    @Test
    fun `computeAggregatedStatsFromEvents computes 24h clock, unique counts, averages, and daily series`() {
        val events = listOf(
            ListeningEventRecord(1, "Track A", "Artist 1", "Album X", "Pop", 180_000L, "2026-12-01 09:15:00"),
            ListeningEventRecord(2, "Track A", "Artist 1", "Album X", "Pop", 120_000L, "2026-12-01 09:45:00"),
            ListeningEventRecord(3, "Track B", "Artist 2", "Album Y", "Rock", 240_000L, "2026-12-02 21:00:00"),
            ListeningEventRecord(4, "Track C", "Artist 2", null, "Rock", 60_000L, "2026-12-02 21:30:00")
        )

        val stats = computeAggregatedStatsFromEvents(
            events = events,
            metric = StatsMetric.TIME,
            zoneId = ZoneOffset.UTC
        )

        assertEquals(4, stats.totalTracksPlayed)
        assertEquals(600L, stats.totalListeningSeconds)

        // 24h listening clock
        assertEquals(2, stats.listeningHabitsHours[9])
        assertEquals(5L, stats.listeningMinutesByHour[9])
        assertEquals(2, stats.listeningHabitsHours[21])
        assertEquals(5L, stats.listeningMinutesByHour[21])
        assertEquals(0, stats.listeningHabitsHours[0])
        assertEquals(0L, stats.listeningMinutesByHour[0])

        // Unique counts
        assertEquals(2, stats.uniqueDaysStreamed)
        assertEquals(3, stats.uniqueTracksCount)
        assertEquals(2, stats.uniqueAlbumsCount)
        assertEquals(2, stats.uniqueArtistsCount)

        // Daily averages: 4 streams / 2 days = 2.0, 10 minutes / 2 days = 5.0
        assertEquals(2.0, stats.avgStreamsPerDay, 0.0001)
        assertEquals(5.0, stats.avgMinutesPerDay, 0.0001)

        // Daily series
        assertEquals(2, stats.dailySeries.size)
        assertEquals(DailyStatPoint("2026-12-01", streams = 2, minutes = 5L), stats.dailySeries[0])
        assertEquals(DailyStatPoint("2026-12-02", streams = 2, minutes = 5L), stats.dailySeries[1])
    }

    @Test
    fun `formatPeriodLabel formats all ranges for offset 0 and -1`() {
        val refDate = LocalDate.of(2026, 12, 30)

        assertEquals("Today", formatPeriodLabel(StatsFilterRange.TODAY, 0, refDate))
        assertEquals("Yesterday", formatPeriodLabel(StatsFilterRange.TODAY, -1, refDate))

        assertEquals("This Week", formatPeriodLabel(StatsFilterRange.SEVEN_DAYS, 0, refDate))
        assertEquals("Last Week", formatPeriodLabel(StatsFilterRange.SEVEN_DAYS, -1, refDate))

        assertEquals("Dec 2026", formatPeriodLabel(StatsFilterRange.THIRTY_DAYS, 0, refDate))
        assertEquals("Nov 2026", formatPeriodLabel(StatsFilterRange.THIRTY_DAYS, -1, refDate))

        assertEquals("2026", formatPeriodLabel(StatsFilterRange.YEAR, 0, refDate))
        assertEquals("2025", formatPeriodLabel(StatsFilterRange.YEAR, -1, refDate))

        assertEquals("Lifetime", formatPeriodLabel(StatsFilterRange.ALL_TIME, 0, refDate))
        assertEquals("Lifetime", formatPeriodLabel(StatsFilterRange.ALL_TIME, -1, refDate))
    }

    @Test
    fun `computeEntityStatsFromEvents computes plays, duration, bounds, and hourly buckets`() {
        val events = listOf(
            ListeningEventRecord(1, "Track A", "Artist 1", "Album X", "Pop", 180_000L, "2026-12-01 08:00:00"),
            ListeningEventRecord(2, "Track A", "Artist 1", "Album X", "Pop", 120_000L, "2026-12-05 20:00:00")
        )

        val entity = computeEntityStatsFromEvents("Track A", "Artist 1", events, ZoneOffset.UTC)
        assertEquals("Track A", entity.title)
        assertEquals("Artist 1", entity.subtitle)
        assertEquals(2, entity.totalPlays)
        assertEquals(300L, entity.totalSeconds)
        assertEquals("2026-12-01 08:00:00", entity.firstPlayedAt)
        assertEquals("2026-12-05 20:00:00", entity.lastPlayedAt)
        assertEquals(1, entity.hourlyStreams[8])
        assertEquals(3L, entity.hourlyMinutes[8])
        assertEquals(1, entity.hourlyStreams[20])
        assertEquals(2L, entity.hourlyMinutes[20])

        val empty = computeEntityStatsFromEvents("Missing", null, emptyList(), ZoneOffset.UTC)
        assertEquals(0, empty.totalPlays)
        assertNull(empty.firstPlayedAt)
        assertNull(empty.lastPlayedAt)
    }
}
