package com.github.libretube.db

import com.github.libretube.LibreTubeApp

object DatabaseHolder {
    private const val DATABASE_NAME = DatabaseFactory.DEFAULT_DATABASE_NAME

    val Database by lazy { createAndroidAppDatabase(LibreTubeApp.instance, DATABASE_NAME) }
}
