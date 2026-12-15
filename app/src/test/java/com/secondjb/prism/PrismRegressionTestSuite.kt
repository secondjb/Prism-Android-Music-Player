package com.secondjb.prism

import com.secondjb.prism.core.data.ArtistSplitRepositoryTest
import com.secondjb.prism.core.data.DateAddedAndSearchRankerTest
import com.secondjb.prism.core.data.PlaylistRepositoryTest
import com.secondjb.prism.core.data.PrismPreferencesRepositoryTest
import com.secondjb.prism.core.metadata.ArtistNameParserTest
import com.secondjb.prism.core.metadata.AudioTagMetadataExtractorTest
import com.secondjb.prism.core.update.UpdateCheckerTest
import com.secondjb.prism.data.MediaStoreAudioRepositoryTest
import com.secondjb.prism.domain.DomainModelsTest
import com.secondjb.prism.playback.PlaybackEngineTest
import com.secondjb.prism.playback.PlaybackRegressionTest
import com.secondjb.prism.playback.QueueAndShuffleTest
import com.secondjb.prism.playback.ReplayGainEngineTest
import com.secondjb.prism.playback.SleepTimerManagerTest
import com.secondjb.prism.stats.ListeningStatsTest
import com.secondjb.prism.sync.DeviceHandoffAndSyncTest
import com.secondjb.prism.sync.StatsOnlySyncAndDiscoveryTest
import com.secondjb.prism.sync.SyncProtocolTest
import com.secondjb.prism.theme.PaletteThemingTest
import com.secondjb.prism.ui.ComponentsTest
import com.secondjb.prism.ui.LibraryUiStateTest
import com.secondjb.prism.ui.lyrics.LrcParserTest
import org.junit.runner.RunWith
import org.junit.runners.Suite

/**
 * Unified Prism Android Regression Test Suite.
 * Executes all domain, playback, theming, UI, lyrics, and sync tests
 * in a single sub-second pass.
 */
@RunWith(Suite::class)
@Suite.SuiteClasses(
    DomainModelsTest::class,
    PaletteThemingTest::class,
    PlaybackEngineTest::class,
    PlaybackRegressionTest::class,
    ReplayGainEngineTest::class,
    QueueAndShuffleTest::class,
    SleepTimerManagerTest::class,
    MediaStoreAudioRepositoryTest::class,
    LibraryUiStateTest::class,
    ComponentsTest::class,
    LrcParserTest::class,
    AudioTagMetadataExtractorTest::class,
    PlaylistRepositoryTest::class,
    PrismPreferencesRepositoryTest::class,
    ArtistNameParserTest::class,
    ArtistSplitRepositoryTest::class,
    DateAddedAndSearchRankerTest::class,
    SyncProtocolTest::class,
    DeviceHandoffAndSyncTest::class,
    StatsOnlySyncAndDiscoveryTest::class,
    SyncBackoffAndLifecycleTest::class,
    ListeningStatsTest::class,
    UpdateCheckerTest::class
)
class PrismRegressionTestSuite
