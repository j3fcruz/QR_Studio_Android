package com.patronhubdevs.qrstudio.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import com.patronhubdevs.qrstudio.data.backup.BackupManager
import com.patronhubdevs.qrstudio.data.db.AppDatabase
import com.patronhubdevs.qrstudio.data.repo.RoomLibraryRepository
import com.patronhubdevs.qrstudio.data.settings.DataStoreSettingsRepository
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.settings.SettingsRepository

/** Single place that wires persistence, so the app module needs no Room or DataStore dependency. Call once per process. */
class DataModule(context: Context) {
    private val app = context.applicationContext
    private val database: AppDatabase by lazy { AppDatabase.build(app) }

    val library: LibraryRepository by lazy { RoomLibraryRepository(database) }
    val settings: SettingsRepository by lazy {
        DataStoreSettingsRepository(PreferenceDataStoreFactory.create(produceFile = { app.preferencesDataStoreFile("settings") }))
    }
    val backup: BackupManager by lazy { BackupManager(app.contentResolver, library) }
}
