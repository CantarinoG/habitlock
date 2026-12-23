package com.habitlock.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.habitlock.app.data.SecretCipher
import com.habitlock.app.data.SettingsRepository
import com.habitlock.core.model.*
import com.habitlock.core.schedule.Occurrence
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class TestModeTest {
    @get:Rule val folder = TemporaryFolder()

    private val habit = Habit("h", "Water", categoryId = "c", startDate = "2026-12-01", time = 60, activeFrom = 0, updatedAt = 0)
    private fun block(day: String) = Occurrence(habit, LocalDate.parse(day), Status.Open)

    @Test fun `a block stays closed only for its day and only in test mode`() = runBlocking {
        val plain = object : SecretCipher {
            override fun encrypt(plain: String) = plain
            override fun decrypt(encoded: String) = encoded
        }
        val repo = SettingsRepository(PreferenceDataStoreFactory.create { File(folder.root, "s.preferences_pb") }, plain)
        suspend fun closed(day: String) = repo.settings.first().isClosed(block(day))

        repo.closeBlock(block("2026-12-23"))
        assertFalse("test mode is off", closed("2026-12-23"))

        repo.setTestMode(true)
        assertFalse("starts clean", closed("2026-12-23"))
        repo.closeBlock(block("2026-12-23"))
        assertTrue(closed("2026-12-23"))
        assertFalse(closed("2026-12-24"))

        repo.setTestMode(false)
        assertFalse(closed("2026-12-23"))
        repo.setTestMode(true)
        assertFalse(closed("2026-12-23"))
    }
}
