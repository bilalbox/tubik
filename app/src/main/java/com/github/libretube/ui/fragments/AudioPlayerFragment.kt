package com.github.libretube.ui.fragments

import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.View
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.github.libretube.R
import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.constants.IntentData
import com.github.libretube.databinding.FragmentAudioPlayerBinding
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.jsonArg
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.navigateVideo
import com.github.libretube.extensions.seekBy
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.extensions.updateIfChanged
import com.github.libretube.helpers.AudioHelper
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.HandlerDelayedTaskScheduler
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PlaybackTimelineScheduler
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.player.PlaybackSession
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.services.OfflinePlayerService
import com.github.libretube.services.OnlinePlayerService
import com.github.libretube.shared.ui.audio.AudioPlayer
import com.github.libretube.shared.ui.audio.AudioPlayerController
import com.github.libretube.shared.ui.audio.AudioPlayerDestination
import com.github.libretube.shared.ui.audio.AudioPlayerHost
import com.github.libretube.shared.ui.audio.AudioPlayerUi
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.controllers.MiniPlayerMotionController
import com.github.libretube.ui.extensions.getSystemInsets
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.sheets.ChaptersBottomSheet
import com.github.libretube.ui.sheets.PlayerSheetPresenter
import com.github.libretube.ui.sheets.VideoOptionsBottomSheet
import com.github.libretube.util.DataSaverMode
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@UnstableApi
class AudioPlayerFragment : Fragment(R.layout.fragment_audio_player) {
    private var _binding: FragmentAudioPlayerBinding? = null
    val binding
        get() = _binding!!

    private val audio = AudioPlayerController()
    private lateinit var audioHelper: AudioHelper
    private val activity
        get() = context as AbstractPlayerHostActivity

    private val viewModel: CommonPlayerViewModel by activityViewModels()
    private val chaptersModel: ChaptersViewModel by activityViewModels()
    private lateinit var motionController: MiniPlayerMotionController

    private var handler = Handler(Looper.getMainLooper())
    private val timelineScheduler = PlaybackTimelineScheduler(HandlerDelayedTaskScheduler(handler))
    private var playerListener: Player.Listener? = null
    private var isPaused = !PlayerHelper.playAutomatically

    var isOffline: Boolean = false
        private set

    private var playerController: MediaController? = null
    private var sheets: PlayerSheetPresenter? = null
    private var artworkJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioHelper = AudioHelper(requireContext())

        isOffline = requireArguments().getBoolean(IntentData.offlinePlayer)

        BackgroundHelper.startMediaService(
            requireContext(),
            if (isOffline) OfflinePlayerService::class.java else OnlinePlayerService::class.java,
        ) {
            if (_binding == null) {
                it.sendCustomCommand(AbstractPlayerService.stopServiceCommand, Bundle.EMPTY)
                it.release()
                return@startMediaService
            }

            playerController = it
            sheets?.close()
            sheets = PlayerSheetPresenter(activity, viewLifecycleOwner, it, video = null)
            handleServiceConnection()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentAudioPlayerBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        // manually apply additional padding for edge-to-edge compatibility
        activity.getSystemInsets()?.let { systemBars ->
            with(binding.audioPlayerMain) {
                setPadding(
                    paddingLeft,
                    paddingTop + systemBars.top,
                    paddingRight,
                    paddingBottom + systemBars.bottom,
                )
            }
        }

        motionController =
            MiniPlayerMotionController(
                binding.playerMotionLayout,
                viewModel.isMiniPlayerVisible,
                activity,
                motionHost,
            )
        initializeTransitionLayout()

        showPlayer()

        chaptersModel.chaptersLiveData.observe(viewLifecycleOwner) { chapters ->
            audio.update { copy(hasChapters = !chapters.isNullOrEmpty()) }
            updateChapterIndex()
        }

        binding.miniPlayerClose.setOnClickListener {
            killFragment(true)
        }

        binding.miniPlayerPause.setOnClickListener {
            playerController?.togglePlayPauseState()
        }

        if (!PlayerHelper.playAutomatically) updatePlayPauseButton()

        updateChapterIndex()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                PlaybackSession.instance.state.collect { sessionState ->
                    audio.update { copy(isMuted = sessionState.isOverloadMuted) }
                }
            }
        }

        motionController.attachBackCallback(viewLifecycleOwner)
    }

    private fun showPlayer() {
        val volume =
            VolumeSwipe(
                { PlayerHelper.swipeGestureEnabled },
                { audioHelper.deviceVolume },
                { audioHelper.deviceVolume = it },
            )
        val ui = AudioPlayerUi(audio, volume, host)
        audio.update { copy(playsNext = PlayerHelper.autoPlayEnabled) }
        binding.audioPlayerMain.apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AppTheme(activity) {
                    val orientation = LocalConfiguration.current.orientation
                    AudioPlayer(ui, orientation == Configuration.ORIENTATION_LANDSCAPE)
                }
            }
        }
    }

    private val host =
        object : AudioPlayerHost {
            override fun togglePlaying() {
                playerController?.togglePlayPauseState()
            }

            override fun seekTo(positionMillis: Long) {
                playerController?.seekTo(positionMillis)
            }

            override fun seek(forward: Boolean) {
                val increment = PlayerHelper.seekIncrement
                playerController?.seekBy(if (forward) increment else -increment)
            }

            override fun skip(next: Boolean) {
                val id = if (next) PlayingQueue.getNext() else PlayingQueue.getPrev()
                if (id != null) playerController?.navigateVideo(id)
            }

            override fun changePlaysNext(playsNext: Boolean) {
                PlayerHelper.autoPlayEnabled = playsNext
                audio.update { copy(playsNext = playsNext) }
            }

            override fun copy(text: String) = ClipboardHelper.save(requireContext(), text = text)

            override fun open(destination: AudioPlayerDestination) {
                when (destination) {
                    AudioPlayerDestination.MINI_PLAYER -> {
                        activity.minimizePlayerContainerLayout()
                        binding.playerMotionLayout.transitionToEnd()
                    }
                    AudioPlayerDestination.CHANNEL -> {
                        val id = playerController?.mediaMetadata?.composer?.toString()
                        NavigationHelper.navigateChannel(requireContext(), id)
                    }
                    AudioPlayerDestination.QUEUE -> sheets?.open(PlayerSheet.QUEUE)
                    AudioPlayerDestination.CHAPTERS -> showChapters()
                    AudioPlayerDestination.SPEED -> sheets?.open(PlayerSheet.PLAYBACK)
                    AudioPlayerDestination.SLEEP_TIMER -> sheets?.open(PlayerSheet.SLEEP_TIMER)
                    AudioPlayerDestination.VIDEO ->
                        PlayingQueue.getCurrent()?.url?.toID()?.let(::switchToVideoMode)
                    AudioPlayerDestination.OPTIONS -> showOptions()
                }
            }
        }

    private fun showChapters() {
        val controller = playerController ?: return
        ChaptersBottomSheet()
            .apply {
                videoSeconds = controller.duration / DateUtils.SECOND_IN_MILLIS
                seekTo = controller::seekTo
            }
            .show(childFragmentManager)
    }

    private fun showOptions() {
        val current = PlayingQueue.getCurrent() ?: return
        VideoOptionsBottomSheet()
            .apply { arguments = legacyBundleOf(jsonArg(IntentData.streamItem, current)) }
            .show(childFragmentManager)
    }

    fun switchToVideoMode(videoId: String) {
        playerController?.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            legacyBundleOf(PlayerCommand.TOGGLE_AUDIO_ONLY_MODE.name to false),
        )

        killFragment(false)

        NavigationHelper.openVideoPlayerFragment(
            context = requireContext(),
            playerData =
                PlayerData(
                    videoId = videoId,
                    isOffline = isOffline,
                ),
            alreadyStarted = true,
        )
    }

    private fun cleanupPlayerCallbacks() {
        timelineScheduler.cancelAll()
        handler.removeCallbacksAndMessages(null)
        playerListener?.let { playerController?.removeListener(it) }
        playerListener = null
    }

    private fun killFragment(stopPlayer: Boolean) {
        viewModel.isMiniPlayerVisible.value = false
        cleanupPlayerCallbacks()

        if (stopPlayer)
            playerController?.sendCustomCommand(
                AbstractPlayerService.stopServiceCommand,
                Bundle.EMPTY,
            )
        sheets?.close()
        sheets = null
        playerController?.release()
        playerController = null

        viewModel.isFullscreen.value = false
        binding.playerMotionLayout.transitionToEnd()
        activity.supportFragmentManager.commit {
            remove(this@AudioPlayerFragment)
        }
    }

    fun playNextVideo(videoId: String) {
        playerController?.navigateVideo(videoId)
    }

    private val motionHost =
        object : MiniPlayerMotionController.Host {
            override val isActive = true

            override fun onMinimizeRequested() {
                binding.audioPlayerContainer.isClickable = false
            }

            override fun onMaximized() = activity.maximizePlayerContainerLayout()

            override fun onMinimized() = activity.minimizePlayerContainerLayout()
        }

    private fun initializeTransitionLayout() {
        activity.setPlayerContainerProgress(0f)

        motionController.attachTransitionListener()

        if (arguments?.getBoolean(IntentData.minimizeByDefault, false) != true) {
            binding.playerMotionLayout.progress = 1f
            binding.playerMotionLayout.transitionToStart()
        } else {
            binding.playerMotionLayout.progress = 0f
            binding.playerMotionLayout.transitionToEnd()
        }
    }

    /** Load the information from a new stream into the UI */
    private fun updateStreamInfo(metadata: MediaMetadata) {
        val binding = _binding ?: return

        audio.update {
            copy(
                title = metadata.title?.toString().orEmpty(),
                uploader = metadata.artist?.toString().orEmpty(),
            )
        }
        binding.miniPlayerTitle.text = metadata.title

        metadata.artworkUri?.let { updateThumbnailAsync(it) }

        updateSeekBar()
    }

    private fun updateThumbnailAsync(thumbnailUri: Uri) {
        artworkJob?.cancel()
        if (DataSaverMode.isEnabled(requireContext()) && !isOffline) {
            audio.update { copy(artwork = null, isLoadingArtwork = false) }
            return
        }

        audio.update { copy(artwork = null, isLoadingArtwork = true) }
        artworkJob = lifecycleScope.launch {
            val bitmap = ImageHelper.getImage(requireContext(), thumbnailUri)
            audio.update { copy(artwork = bitmap?.asImageBitmap(), isLoadingArtwork = false) }
            _binding?.miniPlayerThumbnail?.setImageBitmap(bitmap)
        }
    }

    private fun isSeekBarUpdateActive(): Boolean {
        val binding = _binding ?: return false
        return isAdded &&
            viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            isVisible &&
            binding.root.isShown
    }

    /** Update the position, duration and text views belonging to the seek bar */
    private fun updateSeekBar() {
        timelineScheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
        val controller = playerController ?: return
        val duration = controller.duration.coerceAtLeast(0)
        val currentPositionMs = if (duration > 0) controller.currentPosition.coerceAtLeast(0) else 0
        audio.update { copy(positionMillis = currentPositionMs, durationMillis = duration) }
        if (duration == 0L) return

        timelineScheduler.evaluateAndSchedulePosition(
            currentPositionMs = currentPositionMs,
            playbackSpeed = controller.playbackParameters.speed,
            isPlaying = controller.isPlaying,
            isViewActive = isSeekBarUpdateActive(),
            onReschedule = this::updateSeekBar,
        )
    }

    private fun updatePlayPauseButton() {
        playerController?.let {
            val binding = _binding ?: return

            val action =
                when {
                    it.isPlaying -> PlayAction.PAUSE
                    it.playbackState == Player.STATE_ENDED -> PlayAction.RESTART
                    else -> PlayAction.PLAY
                }
            audio.update { copy(playAction = action) }
            val iconRes = PlayerHelper.getPlayPauseActionIcon(it)
            binding.miniPlayerPause.setImageResource(iconRes)
        }
    }

    private fun handleServiceConnection() {
        playerListener?.let { playerController?.removeListener(it) }
        val listener =
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    super.onIsPlayingChanged(isPlaying)

                    updatePlayPauseButton()
                    isPaused = !isPlaying
                    updateSeekBar()
                    updateChapterIndex()
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    super.onPositionDiscontinuity(oldPosition, newPosition, reason)
                    updateSeekBar()
                    updateChapterIndex()
                }

                override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                    super.onPlaybackParametersChanged(playbackParameters)
                    updateSeekBar()
                    updateChapterIndex()
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    super.onTimelineChanged(timeline, reason)
                    updateSeekBar()
                    updateChapterIndex()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    super.onPlaybackStateChanged(playbackState)
                    updatePlayPauseButton()
                    updateSeekBar()
                    updateChapterIndex()
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    super.onMediaMetadataChanged(mediaMetadata)

                    updateStreamInfo(mediaMetadata)
                    // JSON-encode as work-around for https://github.com/androidx/media/issues/564
                    val chapters: List<ChapterSegment>? =
                        mediaMetadata.extras?.getString(IntentData.chapters)?.let {
                            JsonHelper.json.decodeFromString(it)
                        }
                    chaptersModel.chaptersLiveData.value = chapters
                    updateChapterIndex()
                }
            }
        playerListener = listener
        playerController?.addListener(listener)
        playerController?.mediaMetadata?.let { updateStreamInfo(it) }
        // JSON-encode as work-around for https://github.com/androidx/media/issues/564
        chaptersModel.chaptersLiveData.value =
            playerController?.mediaMetadata?.extras?.getString(IntentData.chapters)?.let {
                JsonHelper.json.decodeFromString(it)
            }

        updatePlayPauseButton()
        updateSeekBar()
        updateChapterIndex()
    }

    override fun onStart() {
        super.onStart()
        if (playerController != null && _binding != null) {
            updateSeekBar()
            updateChapterIndex()
        }
    }

    override fun onResume() {
        super.onResume()
        if (playerController != null && _binding != null) {
            updateSeekBar()
            updateChapterIndex()
        }
    }

    override fun onStop() {
        timelineScheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
        timelineScheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
        super.onStop()
    }

    override fun onDestroyView() {
        cleanupPlayerCallbacks()
        super.onDestroyView()
        _binding = null
    }

    private fun updateChapterIndex() {
        if (_binding == null) {
            timelineScheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
            return
        }
        val controller =
            playerController
                ?: run {
                    timelineScheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
                    return
                }

        val currentIndex =
            timelineScheduler.evaluateAndScheduleChapters(
                currentPositionMs = controller.currentPosition,
                playbackSpeed = controller.playbackParameters.speed,
                isPlaying = controller.isPlaying,
                isViewAttached = _binding != null,
                chapters = chaptersModel.chapters,
                onReschedule = this::updateChapterIndex,
            )
        chaptersModel.currentChapterIndex.updateIfChanged(currentIndex ?: return)
    }
}
