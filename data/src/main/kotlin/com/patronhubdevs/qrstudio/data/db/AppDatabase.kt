package com.patronhubdevs.qrstudio.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(entities = [LibraryItemEntity::class, FolderEntity::class], version = AppDatabase.VERSION, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        const val VERSION = 1
        const val NAME = "qrstudio.db"

        /**
         * Every schema change after version 1 MUST add a Migration here (and commit the new schemas/<n>.json).
         * Destructive fallback is deliberately NOT enabled: silently wiping a user's library is never acceptable.
         * Version 1 is the initial schema, so there is nothing to migrate yet.
         */
        val MIGRATIONS: Array<Migration> = emptyArray()

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
