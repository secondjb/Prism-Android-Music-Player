package com.secondjb.prism.ui

import com.secondjb.prism.ui.icons.PrismIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrismIconsTest {

    @Test
    fun autoMirroredIconsHaveAutoMirrorEnabledAndNonEmptyPaths() {
        val autoMirroredIcons = listOf(
            "ArrowBack" to PrismIcons.AutoMirrored.ArrowBack,
            "ArrowForward" to PrismIcons.AutoMirrored.ArrowForward,
            "List" to PrismIcons.AutoMirrored.List,
            "PlaylistAdd" to PrismIcons.AutoMirrored.PlaylistAdd,
            "PlaylistPlay" to PrismIcons.AutoMirrored.PlaylistPlay,
            "QueueMusic" to PrismIcons.AutoMirrored.QueueMusic,
            "Sort" to PrismIcons.AutoMirrored.Sort,
            "ViewList" to PrismIcons.AutoMirrored.ViewList,
            "VolumeDown" to PrismIcons.AutoMirrored.VolumeDown,
            "VolumeMute" to PrismIcons.AutoMirrored.VolumeMute,
            "VolumeUp" to PrismIcons.AutoMirrored.VolumeUp,
        )

        assertEquals(11, autoMirroredIcons.size)
        for ((name, icon) in autoMirroredIcons) {
            assertNotNull("AutoMirrored.$name should not be null", icon)
            assertTrue("AutoMirrored.$name must have autoMirror = true", icon.autoMirror)
            assertTrue("AutoMirrored.$name must have non-empty root path", icon.root.size > 0)
        }
    }

    @Test
    fun outlinedIconsAreNonNullWithNonEmptyPaths() {
        val outlinedIcons = listOf(
            "DeleteOutline" to PrismIcons.Outlined.DeleteOutline,
            "Home" to PrismIcons.Outlined.Home,
            "LibraryMusic" to PrismIcons.Outlined.LibraryMusic,
            "PushPin" to PrismIcons.Outlined.PushPin,
            "Settings" to PrismIcons.Outlined.Settings,
            "StarBorder" to PrismIcons.Outlined.StarBorder,
            "Timer" to PrismIcons.Outlined.Timer,
        )

        assertEquals(7, outlinedIcons.size)
        for ((name, icon) in outlinedIcons) {
            assertNotNull("Outlined.$name should not be null", icon)
            assertTrue("Outlined.$name must have non-empty root path", icon.root.size > 0)
        }
    }

    @Test
    fun filledIconsAreNonNullWithNonEmptyPaths() {
        val filledIcons = listOf(
            "Add" to PrismIcons.Filled.Add,
            "Album" to PrismIcons.Filled.Album,
            "Audiotrack" to PrismIcons.Filled.Audiotrack,
            "AutoAwesome" to PrismIcons.Filled.AutoAwesome,
            "BluetoothAudio" to PrismIcons.Filled.BluetoothAudio,
            "BookmarkAdd" to PrismIcons.Filled.BookmarkAdd,
            "Cable" to PrismIcons.Filled.Cable,
            "CameraAlt" to PrismIcons.Filled.CameraAlt,
            "Check" to PrismIcons.Filled.Check,
            "CheckCircle" to PrismIcons.Filled.CheckCircle,
            "ChevronRight" to PrismIcons.Filled.ChevronRight,
            "Close" to PrismIcons.Filled.Close,
            "CloudDownload" to PrismIcons.Filled.CloudDownload,
            "CloudOff" to PrismIcons.Filled.CloudOff,
            "CloudUpload" to PrismIcons.Filled.CloudUpload,
            "Computer" to PrismIcons.Filled.Computer,
            "ContentPaste" to PrismIcons.Filled.ContentPaste,
            "Delete" to PrismIcons.Filled.Delete,
            "DeleteOutline" to PrismIcons.Filled.DeleteOutline,
            "Devices" to PrismIcons.Filled.Devices,
            "DragHandle" to PrismIcons.Filled.DragHandle,
            "Edit" to PrismIcons.Filled.Edit,
            "Equalizer" to PrismIcons.Filled.Equalizer,
            "Favorite" to PrismIcons.Filled.Favorite,
            "FavoriteBorder" to PrismIcons.Filled.FavoriteBorder,
            "FlashOff" to PrismIcons.Filled.FlashOff,
            "FlashOn" to PrismIcons.Filled.FlashOn,
            "Folder" to PrismIcons.Filled.Folder,
            "FolderOff" to PrismIcons.Filled.FolderOff,
            "Fullscreen" to PrismIcons.Filled.Fullscreen,
            "FullscreenExit" to PrismIcons.Filled.FullscreenExit,
            "GraphicEq" to PrismIcons.Filled.GraphicEq,
            "GridView" to PrismIcons.Filled.GridView,
            "Home" to PrismIcons.Filled.Home,
            "Info" to PrismIcons.Filled.Info,
            "KeyboardArrowDown" to PrismIcons.Filled.KeyboardArrowDown,
            "Language" to PrismIcons.Filled.Language,
            "LibraryMusic" to PrismIcons.Filled.LibraryMusic,
            "Lightbulb" to PrismIcons.Filled.Lightbulb,
            "Lyrics" to PrismIcons.Filled.Lyrics,
            "Mic" to PrismIcons.Filled.Mic,
            "MoreVert" to PrismIcons.Filled.MoreVert,
            "MusicNote" to PrismIcons.Filled.MusicNote,
            "Palette" to PrismIcons.Filled.Palette,
            "Pause" to PrismIcons.Filled.Pause,
            "Person" to PrismIcons.Filled.Person,
            "PhoneAndroid" to PrismIcons.Filled.PhoneAndroid,
            "PlayArrow" to PrismIcons.Filled.PlayArrow,
            "PlaylistAdd" to PrismIcons.Filled.PlaylistAdd,
            "PushPin" to PrismIcons.Filled.PushPin,
            "QrCode" to PrismIcons.Filled.QrCode,
            "QrCodeScanner" to PrismIcons.Filled.QrCodeScanner,
            "Radio" to PrismIcons.Filled.Radio,
            "Refresh" to PrismIcons.Filled.Refresh,
            "Repeat" to PrismIcons.Filled.Repeat,
            "RepeatOne" to PrismIcons.Filled.RepeatOne,
            "Schedule" to PrismIcons.Filled.Schedule,
            "Search" to PrismIcons.Filled.Search,
            "Settings" to PrismIcons.Filled.Settings,
            "Shuffle" to PrismIcons.Filled.Shuffle,
            "SkipNext" to PrismIcons.Filled.SkipNext,
            "SkipPrevious" to PrismIcons.Filled.SkipPrevious,
            "Speed" to PrismIcons.Filled.Speed,
            "Star" to PrismIcons.Filled.Star,
            "Sync" to PrismIcons.Filled.Sync,
            "TextIncrease" to PrismIcons.Filled.TextIncrease,
            "Translate" to PrismIcons.Filled.Translate,
            "Usb" to PrismIcons.Filled.Usb,
            "Waves" to PrismIcons.Filled.Waves,
            "Wifi" to PrismIcons.Filled.Wifi,
            "WifiTethering" to PrismIcons.Filled.WifiTethering,
        )

        assertEquals(71, filledIcons.size)
        for ((name, icon) in filledIcons) {
            assertNotNull("Filled.$name should not be null", icon)
            assertTrue("Filled.$name must have non-empty root path", icon.root.size > 0)
        }
    }
}
