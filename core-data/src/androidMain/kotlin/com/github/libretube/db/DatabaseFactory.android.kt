package com.github.libretube.db

import android.content.Context
import androidx.room.Room

fun createAndroidAppDatabase(
    context: Context,
    name: String = DatabaseFactory.DEFAULT_DATABASE_NAME,
): AppDatabase =
    Room.databaseBuilder<AppDatabase>(context = context, name = name)
        .apply { @Suppress("SpreadOperator") addMigrations(*DatabaseMigrations.ALL) }
        .build()
