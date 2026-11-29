package com.github.libretube.db

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

fun createJvmAppDatabase(filePath: String): AppDatabase =
    Room.databaseBuilder<AppDatabase>(name = filePath)
        .setDriver(BundledSQLiteDriver())
        .apply { @Suppress("SpreadOperator") addMigrations(*DatabaseMigrations.ALL) }
        .build()

fun createInMemoryJvmAppDatabase(): AppDatabase =
    Room.inMemoryDatabaseBuilder<AppDatabase>()
        .setDriver(BundledSQLiteDriver())
        .apply { @Suppress("SpreadOperator") addMigrations(*DatabaseMigrations.ALL) }
        .build()
