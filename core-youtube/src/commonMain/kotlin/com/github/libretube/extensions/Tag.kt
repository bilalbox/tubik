package com.github.libretube.extensions

// Legacy extension name preserved across :app and :core-domain callers.
@Suppress("FunctionNaming") fun Any.TAG(): String = this::class.java.name
