package com.github.libretube.ui.browse

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/** Follows the activity for as long as something in it is shown. */
internal class ShownLifecycle(
    private val parent: Lifecycle,
    private val onEvent: (Lifecycle.Event) -> Unit,
) : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val observer = LifecycleEventObserver { _, event -> handle(event) }

    init {
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun follow() = parent.addObserver(observer)

    private fun handle(event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_CREATE) return
        lifecycle.handleLifecycleEvent(event)
        onEvent(event)
    }

    fun end() {
        parent.removeObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            onEvent(Lifecycle.Event.ON_STOP)
        }
        if (lifecycle.currentState != Lifecycle.State.DESTROYED) {
            lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }
}
