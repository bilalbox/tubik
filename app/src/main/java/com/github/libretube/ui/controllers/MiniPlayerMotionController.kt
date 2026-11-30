package com.github.libretube.ui.controllers

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.annotation.VisibleForTesting
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.constraintlayout.motion.widget.TransitionAdapter
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.MutableLiveData
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import kotlin.math.absoluteValue

/**
 * Moves a player between its full and its mini size, by swiping or with the (predictive) back
 * gesture. Shared by the video and the audio player; [host] adds what only one of them does.
 */
class MiniPlayerMotionController(
    private val motionLayout: MotionLayout,
    private val isMiniPlayerVisible: MutableLiveData<Boolean>,
    private val activity: AbstractPlayerHostActivity,
    private val host: Host,
) {
    interface Host {
        /** Whether the player's view still exists. */
        val isActive: Boolean

        /** @return whether the back press was used for something else than minimizing the player */
        fun onBackPressed(): Boolean = false

        fun onMinimizeRequested() = Unit

        fun onMoving() = Unit

        fun onMaximized()

        fun onMinimized()

        fun onSettled() = Unit
    }

    private var transitionStartId = 0
    private var transitionEndId = 0

    @VisibleForTesting
    internal val backCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (host.onBackPressed()) return

                host.onMinimizeRequested()
                motionLayout.transitionToEnd()
                activity.minimizePlayerContainerLayout()
                activity.requestOrientationChange()
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                motionLayout.progress = backEvent.progress
            }

            override fun handleOnBackCancelled() {
                motionLayout.transitionToStart()
            }
        }

    @VisibleForTesting
    internal val transitionListener =
        object : TransitionAdapter() {
            override fun onTransitionChange(
                motionLayout: MotionLayout?,
                startId: Int,
                endId: Int,
                progress: Float,
            ) {
                if (!host.isActive) return

                activity.setPlayerContainerProgress(progress.absoluteValue)
                host.onMoving()
                transitionEndId = endId
                transitionStartId = startId
            }

            override fun onTransitionCompleted(motionLayout: MotionLayout?, currentId: Int) {
                if (!host.isActive) return

                if (currentId == transitionStartId) {
                    isMiniPlayerVisible.value = false
                    host.onMaximized()
                } else if (currentId == transitionEndId) {
                    isMiniPlayerVisible.value = true
                    host.onMinimized()
                }
                host.onSettled()
            }
        }

    fun attachTransitionListener() = motionLayout.addTransitionListener(transitionListener)

    fun attachBackCallback(owner: LifecycleOwner) {
        activity.onBackPressedDispatcher.addCallback(owner, backCallback)

        isMiniPlayerVisible.observe(owner) { isMiniPlayerVisible ->
            // re-add the callback on top of the back pressed dispatcher listeners stack,
            // so that it's the first one to become called while the full player is visible
            if (!isMiniPlayerVisible) {
                backCallback.remove()
                activity.onBackPressedDispatcher.addCallback(owner, backCallback)
            }

            // if the player is minimized, the fragment behind the player should handle the event
            backCallback.isEnabled = !isMiniPlayerVisible
        }
    }
}
