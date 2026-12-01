package com.github.libretube.ui.audio

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.sheets.PlayerSheetPresenter

/** The sheets of what is connected at the moment. */
internal class AudioSheets(private val activity: BaseActivity) {
    private class Owner : LifecycleOwner {
        override val lifecycle =
            LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private var owner: Owner? = null
    private var connection: AudioConnection? = null
    private var presenter: PlayerSheetPresenter? = null

    fun open(connection: AudioConnection?, sheet: PlayerSheet) {
        if (connection !== this.connection) close()
        if (connection != null && presenter == null) {
            val owner = Owner().also { this.owner = it }
            this.connection = connection
            presenter = connection.sheets(activity, owner)
        }
        presenter?.open(sheet)
    }

    /** The player is gone or was replaced. Destroying the owner closes the presenter. */
    fun close() {
        owner?.lifecycle?.currentState = Lifecycle.State.DESTROYED
        owner = null
        connection = null
        presenter = null
    }
}
