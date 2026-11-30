package com.blueskk.narro.app.data.local.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.UUID
import org.junit.runner.RunWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

@RunWith(AndroidJUnit4::class)
class VoicePreferenceTest {
    @Test
    fun voiceAndLocaleSurviveReopeningAndCanBeResetTogether() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "voice-test-${UUID.randomUUID()}").apply { mkdirs() }
        val file = directory.resolve("test.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            var repository = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            repository.setVoice("test-ko-voice", "ko-KR")
            scope.cancel()
            scope.coroutineContext[Job]!!.join()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            repository = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            assertEquals("test-ko-voice", repository.settings.first().voiceName)
            assertEquals("ko-KR", repository.settings.first().voiceLocaleTag)
            repository.setVoice(null, "ko-KR")
            assertNull(repository.settings.first().voiceName)
            assertEquals("ko-KR", repository.settings.first().voiceLocaleTag)
            repository.setVoice(null, null)
            assertNull(repository.settings.first().voiceName)
            assertNull(repository.settings.first().voiceLocaleTag)
        } finally {
            scope.cancel()
            scope.coroutineContext[Job]!!.join()
            directory.deleteRecursively()
        }
    }
}
