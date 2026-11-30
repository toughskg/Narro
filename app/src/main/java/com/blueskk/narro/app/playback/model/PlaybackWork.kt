package com.blueskk.narro.app.playback.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** A cancellable group for startup, resume and preloading; saving positions has a separate lifetime. */
internal class PlaybackWork(private val parent: CoroutineScope) {
    private var job = SupervisorJob(parent.coroutineContext[Job])

    fun launch(block: suspend CoroutineScope.() -> Unit): Job =
        CoroutineScope(parent.coroutineContext + job).launch(block = block)

    fun cancel() {
        job.cancel()
        job = SupervisorJob(parent.coroutineContext[Job])
    }

    fun close() = job.cancel()
}
