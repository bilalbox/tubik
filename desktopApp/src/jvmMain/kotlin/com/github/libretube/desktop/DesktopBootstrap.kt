package com.github.libretube.desktop

import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.data.settings.FileSettingsStore
import com.github.libretube.data.settings.PreferenceMigrations
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.db.createJvmAppDatabase
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.youtube.DefaultTransportParametersProvider
import com.github.libretube.youtube.YouTubeRuntime
import java.nio.file.Files
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The desktop counterpart of Android's `TubikCoreBootstrap`. */
class DesktopBootstrap(
    paths: DesktopPaths,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    val settings: SettingsStore
    val authSettings: SettingsStore
    val database: AppDatabase by lazy { createJvmAppDatabase(paths.database.toString()) }

    init {
        Files.createDirectories(paths.dataDir)
        settings = FileSettingsStore(paths.settings).also(PreferenceMigrations::migrate)
        authSettings = FileSettingsStore(paths.authSettings)
    }

    suspend fun subscriptions(): List<LocalSubscription> =
        withContext(io) { database.localSubscriptionDao().getAll() }

    fun install() {
        // ADR-0006: desktop uses the plain transport values, which equal what Android decodes.
        YouTubeRuntime.transportParameters = DefaultTransportParametersProvider
        // No PoToken provider until plan 032; the default factory fails instead of guessing.
        YouTubeRuntime.supportsWebViewProvider = { false }

        DomainRuntime.databaseProvider = { database }
        DomainRuntime.settingsProvider = { settings }
        DomainRuntime.authSettingsProvider = { authSettings }

        // Every lookup goes through the Allowlist, as on Android.
        MediaServiceRepository.instanceProvider = { AllowlistMediaServiceRepository() }
    }
}
