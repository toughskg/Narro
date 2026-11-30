package com.blueskk.narro.app.playback.service

import com.blueskk.narro.app.playback.model.PlaybackWork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackWorkTest {
    @Test
    fun pauseCancelsStartupAndPreloadingWhileNewSessionCanRun() = runBlocking {
        val work = PlaybackWork(this)
        val diskRead = CompletableDeferred<Unit>()
        var startupSpoke = false
        var preloadSpoke = false
        try {
            val startup = work.launch { diskRead.await(); startupSpoke = true }
            val preload = work.launch { diskRead.await(); preloadSpoke = true }
            yield()
            work.cancel()
            diskRead.complete(Unit)
            startup.join()
            preload.join()
            assertFalse(startupSpoke)
            assertFalse(preloadSpoke)
            var resumed = false
            work.launch { resumed = true }.join()
            assertTrue(resumed)
        } finally {
            work.close()
        }
    }
}
