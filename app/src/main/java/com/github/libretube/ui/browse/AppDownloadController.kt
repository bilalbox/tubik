package com.github.libretube.ui.browse

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.extensions.nioPath
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.obj.DownloadStatus
import com.github.libretube.services.DownloadService
import com.github.libretube.shared.ui.downloads.DownloadController
import com.github.libretube.shared.ui.downloads.DownloadEvent
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** Connects to [DownloadService] whenever it runs, between [start] and [stop]. */
class AppDownloadController(
    private val context: Context,
    private val scope: CoroutineScope,
) : DownloadController {
    override val events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = BUFFER)

    private val running = mutableSetOf<Int>()
    private var service: DownloadService? = null
    private var isBound = false
    private val pending = mutableListOf<Int>()
    private var job: Job? = null

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val connected = (binder as DownloadService.LocalBinder).getService()
                service = connected
                pending.forEach(connected::resume)
                pending.clear()
                job?.cancel()
                job = scope.launch {
                    connected.downloadFlow.collect { (id, status) -> onStatus(id, status) }
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) = onStopped()
        }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == DownloadService.ACTION_SERVICE_STARTED) {
                    bind()
                } else {
                    // it only really stops, and can be started again, once nothing is bound to it
                    unbind()
                    onStopped()
                }
            }
        }

    fun start() {
        val filter =
            IntentFilter().apply {
                addAction(DownloadService.ACTION_SERVICE_STARTED)
                addAction(DownloadService.ACTION_SERVICE_STOPPED)
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (DownloadService.IS_DOWNLOAD_RUNNING) bind()
    }

    fun stop() {
        context.unregisterReceiver(receiver)
        unbind()
        onStopped()
    }

    private fun bind() {
        if (isBound) return
        val intent = Intent(context, DownloadService::class.java)
        isBound = context.bindService(intent, connection, 0)
    }

    private fun unbind() {
        if (isBound) context.unbindService(connection)
        isBound = false
    }

    private fun onStatus(id: Int, status: DownloadStatus) {
        val isRunning = status is DownloadStatus.Progress
        if (isRunning) running += id else running -= id
        events.tryEmit(DownloadEvent(id, isRunning))
    }

    private fun onStopped() {
        job?.cancel()
        service = null
        running.forEach { events.tryEmit(DownloadEvent(it, isRunning = false)) }
        running.clear()
    }

    override fun toggle(itemIds: List<Int>) {
        val service = service
        if (service == null) {
            DownloadHelper.startDownloadService(context)
            // Android delivers extras only to the first one that binds to a service
            pending += itemIds
            bind()
        } else if (itemIds.any(service::isDownloading)) {
            itemIds.forEach(service::pause)
        } else {
            itemIds.forEach(service::resume)
        }
    }

    override fun resumeAll() {
        val intent = Intent(context, DownloadService::class.java)
        intent.action = DownloadService.ACTION_RESUME_ALL
        context.startService(intent)
        bind()
    }

    override fun bytes(entry: DownloadWithItems): Map<Int, Long> =
        entry.downloadItems.associate { item ->
            val file = item.nioPath
            item.id to runCatching { if (file.exists()) file.fileSize() else 0L }.getOrDefault(0L)
        }

    override suspend fun delete(entry: DownloadWithItems) =
        DownloadHelper.deleteDownloadIncludingFiles(entry)

    private companion object {
        const val BUFFER = 64
    }
}
