package com.github.libretube.player

// Spike-only stand-ins so the Android engine wrapper compiles unchanged on a desktop JVM.
annotation class Keep

object Log {
    fun w(tag: String, msg: String) = System.err.println("W/$tag: $msg")

    fun w(tag: String, msg: String, t: Throwable?) = System.err.println("W/$tag: $msg $t")

    fun e(tag: String, msg: String, t: Throwable? = null) = System.err.println("E/$tag: $msg $t")

    fun i(tag: String, msg: String) = println("I/$tag: $msg")

    fun d(tag: String, msg: String) = Unit
}

object Build {
    val MANUFACTURER: String? = System.getProperty("os.name")
    val MODEL: String? = System.getProperty("os.arch")
}
