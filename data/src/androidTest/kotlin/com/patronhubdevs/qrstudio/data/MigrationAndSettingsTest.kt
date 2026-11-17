package com.patronhubdevs.qrstudio.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.patronhubdevs.qrstudio.data.db.AppDatabase
import com.patronhubdevs.qrstudio.data.settings.DataStoreSettingsRepository
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.domain.settings.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class MigrationAndSettingsTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory())

    /** Validates the committed schema JSON for the current version, and runs every registered migration to the latest version. */
    @Test fun currentSchemaCreatesAndAllMigrationsValidate() {
        helper.createDatabase("migration-test", 1).close()
        helper.runMigrationsAndValidate("migration-test", AppDatabase.VERSION, true, *AppDatabase.MIGRATIONS).close()
    }

    @Test fun everyVersionBumpHasAMigration() = assertTrue("a Migration is required for every version bump", AppDatabase.MIGRATIONS.size >= AppDatabase.VERSION - 1)

    private fun repo(name: String): DataStoreSettingsRepository {
        val dir = ApplicationProvider.getApplicationContext<Context>().cacheDir
        val file = File(dir, "$name-${System.nanoTime()}.preferences_pb")
        return DataStoreSettingsRepository(PreferenceDataStoreFactory.create(produceFile = { file }))
    }

    @Test fun settingsDefaultsAreOfflineFirstAndPrivate() = runBlocking {
        val s = repo("defaults").settings.first()
        assertEquals(AppSettings(), s); assertEquals("", s.reputationApiKey); assertEquals(ThemeMode.SYSTEM, s.theme)
    }

    @Test fun settingsPersistAndUpdateAtomically() = runBlocking {
        val r = repo("persist")
        r.update { it.copy(theme = ThemeMode.DARK, autoSaveScans = false, defaultScanMode = ScanMode.CONTINUOUS, defaultErrorCorrection = ErrorCorrectionLevel.H) }
        r.update { it.copy(vibrateOnScan = false) }
        val s = r.settings.first()
        assertEquals(ThemeMode.DARK, s.theme); assertEquals(false, s.autoSaveScans); assertEquals(false, s.vibrateOnScan)
        assertEquals(ScanMode.CONTINUOUS, s.defaultScanMode); assertEquals(ErrorCorrectionLevel.H, s.defaultErrorCorrection)
    }
}
