package com.github.libretube.db

import androidx.annotation.VisibleForTesting
import com.github.libretube.LibreTubeApp

object DatabaseHolder {
    private const val DATABASE_NAME = DatabaseFactory.DEFAULT_DATABASE_NAME

    private val appDatabase by lazy {
        createAndroidAppDatabase(LibreTubeApp.instance, DATABASE_NAME)
    }

    /** Replaces the app's database in tests, which have no app to open it with. */
    @VisibleForTesting var testDatabase: AppDatabase? = null

    val Database: AppDatabase
        get() = testDatabase ?: appDatabase
}
