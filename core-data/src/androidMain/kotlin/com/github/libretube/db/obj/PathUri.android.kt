package com.github.libretube.db.obj

import kotlin.io.path.Path

actual fun pathToFileUri(path: String): String = Path(path).toUri().toString()
