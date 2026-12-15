package com.secondjb.prism.core.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrismPreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `allSongsQuickAction defaults to FAVORITE and persists across instances`() {
        val prefs = InMemorySharedPreferences()
        val repo1 = PrismPreferencesRepository(prefs, tempFolder.root)

        assertEquals(AllSongsQuickAction.FAVORITE.key, repo1.preferences.value.allSongsQuickAction)

        repo1.setAllSongsQuickAction(AllSongsQuickAction.ADD_TO_QUEUE.key)
        assertEquals(AllSongsQuickAction.ADD_TO_QUEUE.key, repo1.preferences.value.allSongsQuickAction)

        val repo2 = PrismPreferencesRepository(prefs, tempFolder.root)
        assertEquals(AllSongsQuickAction.ADD_TO_QUEUE.key, repo2.preferences.value.allSongsQuickAction)

        repo2.setAllSongsQuickAction(AllSongsQuickAction.PLAY_NEXT.key)
        val repo3 = PrismPreferencesRepository(prefs, tempFolder.root)
        assertEquals(AllSongsQuickAction.PLAY_NEXT.key, repo3.preferences.value.allSongsQuickAction)

        // Unknown values normalize safely back to FAVORITE
        repo3.setAllSongsQuickAction("INVALID_OPTION")
        assertEquals(AllSongsQuickAction.FAVORITE.key, repo3.preferences.value.allSongsQuickAction)
    }

    @Test
    fun `sleepTimerFinishLastSong defaults to false and persists across instances`() {
        val prefs = InMemorySharedPreferences()
        val repo1 = PrismPreferencesRepository(prefs, tempFolder.root)

        assertFalse(repo1.preferences.value.sleepTimerFinishLastSong)

        repo1.setSleepTimerFinishLastSong(true)
        assertTrue(repo1.preferences.value.sleepTimerFinishLastSong)

        val repo2 = PrismPreferencesRepository(prefs, tempFolder.root)
        assertTrue(repo2.preferences.value.sleepTimerFinishLastSong)

        repo2.setSleepTimerFinishLastSong(false)
        val repo3 = PrismPreferencesRepository(prefs, tempFolder.root)
        assertFalse(repo3.preferences.value.sleepTimerFinishLastSong)
    }

    @Test
    fun `statsOnlySync defaults to false and persists across instances`() {
        val prefs = InMemorySharedPreferences()
        val repo1 = PrismPreferencesRepository(prefs, tempFolder.root)

        assertFalse(repo1.preferences.value.statsOnlySync)

        repo1.setStatsOnlySync(true)
        assertTrue(repo1.preferences.value.statsOnlySync)

        val repo2 = PrismPreferencesRepository(prefs, tempFolder.root)
        assertTrue(repo2.preferences.value.statsOnlySync)

        repo2.setStatsOnlySync(false)
        val repo3 = PrismPreferencesRepository(prefs, tempFolder.root)
        assertFalse(repo3.preferences.value.statsOnlySync)
    }

    @Test
    fun `getOrCreateLocalDeviceId returns stable UUID across instances`() {
        val prefs = InMemorySharedPreferences()
        val repo1 = PrismPreferencesRepository(prefs, tempFolder.root)
        val id1 = repo1.getOrCreateLocalDeviceId()
        assertTrue(id1.isNotBlank())

        val repo2 = PrismPreferencesRepository(prefs, tempFolder.root)
        val id2 = repo2.getOrCreateLocalDeviceId()
        assertEquals(id1, id2)
    }

    @Test
    fun `savePairedDevice deduplicates by stable deviceId across IP and token updates`() {
        val prefs = InMemorySharedPreferences()
        val repo = PrismPreferencesRepository(prefs, tempFolder.root)

        val initial = PairedDevice(
            id = "desktop-uuid-abc",
            deviceId = "desktop-uuid-abc",
            name = "Studio PC",
            host = "192.168.1.15",
            port = 9876,
            token = "old-token-123",
            isFamilyMember = true
        )
        repo.savePairedDevice(initial)

        val afterDhcpAndRotate = PairedDevice(
            id = "desktop-uuid-abc",
            deviceId = "desktop-uuid-abc",
            name = "Studio PC",
            host = "192.168.1.88",
            port = 9876,
            token = "new-token-456",
            isFamilyMember = true
        )
        repo.savePairedDevice(afterDhcpAndRotate)

        assertEquals(1, repo.pairedDevices.value.size)
        val saved = repo.pairedDevices.value.first()
        assertEquals("desktop-uuid-abc", saved.deviceId)
        assertEquals("192.168.1.88", saved.host)
        assertEquals("new-token-456", saved.token)
        assertTrue(saved.isFamilyMember)
    }
}

private class InMemorySharedPreferences : SharedPreferences {
    private val data = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(data)
    override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (data[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = data.containsKey(key)
    override fun edit(): SharedPreferences.Editor = EditorImpl()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private var clearAll = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = values?.toSet()
        }
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }
        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = null
        }
        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
        override fun commit(): Boolean {
            apply()
            return true
        }
        override fun apply() {
            if (clearAll) data.clear()
            for ((k, v) in pending) {
                if (v == null) data.remove(k) else data[k] = v
            }
        }
    }
}
