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
import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.youtube.DefaultTransportParametersProvider
import com.github.libretube.youtube.YouTubeRuntime
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The desktop counterpart of Android's `TubikCoreBootstrap`. */
class DesktopBootstrap(
    private val paths: DesktopPaths,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    val settings: SettingsStore
    val authSettings: SettingsStore
    /** OS default Videos/Movies `Tubik/` root (preference may override for new downloads). */
    val osDownloadRoot: Path
        get() = paths.downloadRoot

    /** OS cache directory for thumbnails and other regenerable files. */
    val cacheDir: Path
        get() = paths.cacheDir

    /**
     * Effective download root for **new** downloads: usable
     * [PreferenceKeys.DESKTOP_DOWNLOAD_LOCATION] or [osDownloadRoot]. Changing the preference does
     * not move existing files; the process-scoped host keeps running with a dynamic path resolver.
     */
    val downloadRoot: Path
        get() = DesktopDownloadRoots.effective(settings, paths.downloadRoot)

    val database: AppDatabase by lazy { createJvmAppDatabase(paths.database.toString()) }

    /** Process-scoped download engine; created after [install] when first needed. */
    private var downloadHostField: DesktopDownloadHost? = null
    private val backgroundScope = CoroutineScope(SupervisorJob() + io)
    private val updateAvailableField = MutableStateFlow<DesktopUpdateManifest?>(null)
    private var updateCheckerField: DesktopUpdateChecker? = null

    @Volatile var onDownloadNotice: (String) -> Unit = {}

    @Volatile var onUpdateNotify: (DesktopUpdateManifest) -> Unit = {}

    val downloadHost: DesktopDownloadHost
        get() =
            downloadHostField
                ?: DesktopDownloadHost(
                        downloadRoot = { downloadRoot },
                        onNotice = { onDownloadNotice(it) },
                    )
                    .also { downloadHostField = it }

    val updateAvailable: StateFlow<DesktopUpdateManifest?> = updateAvailableField.asStateFlow()

    val updateChecker: DesktopUpdateChecker
        get() =
            updateCheckerField
                ?: DesktopUpdateChecker(
                        settings = settings,
                        scope = backgroundScope,
                        io = io,
                        onAvailable = { updateAvailableField.value = it },
                        onNotify = { onUpdateNotify(it) },
                    )
                    .also { updateCheckerField = it }

    init {
        Files.createDirectories(paths.dataDir)
        Files.createDirectories(paths.downloadRoot)
        settings = FileSettingsStore(paths.settings).also(PreferenceMigrations::migrate)
        authSettings = FileSettingsStore(paths.authSettings)
    }

    /** Hides the banner for good, until a newer version is out. */
    fun dismissUpdateBanner() {
        updateAvailableField.value?.let(updateChecker.rules::dismiss)
        hideUpdateBanner()
    }

    /** Hides the banner for now; it is back at the next launch if the update isn't installed. */
    fun hideUpdateBanner() {
        updateAvailableField.value = null
    }

    fun disposeDownloads() {
        downloadHostField?.dispose()
        downloadHostField = null
    }

    fun disposeBackground() {
        updateCheckerField?.stop()
        updateCheckerField = null
        backgroundScope.cancel()
    }

    suspend fun subscriptions(): List<LocalSubscription> =
        withContext(io) { database.localSubscriptionDao().getAll() }

    private val extractorInitialized = AtomicBoolean(false)

    private fun ensureExtractorInitialized() {
        if (extractorInitialized.compareAndSet(false, true)) {
            NewPipeExtractorInstance.init()
        }
    }

    fun install() {
        // ADR-0006: desktop uses the plain transport values, which equal what Android decodes.
        YouTubeRuntime.transportParameters = DefaultTransportParametersProvider
        // No PoToken provider until plan 032; the default factory fails instead of guessing.
        YouTubeRuntime.supportsWebViewProvider = { false }

        DomainRuntime.databaseProvider = { database }
        DomainRuntime.settingsProvider = { settings }
        DomainRuntime.authSettingsProvider = { authSettings }
        DomainRuntime.playlistFetcher = { id, type ->
            when (type) {
                PlaylistType.PUBLIC -> MediaServiceRepository.instance.getPlaylist(id)
                else -> UserDataRepository.instance.getPlaylist(id)
            }
        }
        DomainRuntime.playlistTypeResolver = { id ->
            if (isYoutubePlaylistId(id)) PlaylistType.PUBLIC else PlaylistType.PRIVATE
        }

        // Every lookup goes through the Allowlist, as on Android.
        MediaServiceRepository.instanceProvider = {
            ensureExtractorInitialized()
            AllowlistMediaServiceRepository()
        }
        // Warm up NewPipe + OkHttp in the background while the window is opening.
        backgroundScope.launch { ensureExtractorInitialized() }
    }
}
