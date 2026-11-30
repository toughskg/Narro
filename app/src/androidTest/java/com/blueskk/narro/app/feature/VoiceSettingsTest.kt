package com.blueskk.narro.app.feature

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.blueskk.narro.app.R
import com.blueskk.narro.app.playback.voice.VoiceCatalogState
import com.blueskk.narro.app.playback.voice.VoiceOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class VoiceSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun selectingAVoiceAndResettingToLanguageDefaultUpdatesTheSetting() {
        val voice = VoiceOption("test-ko-voice", "ko-KR", false)
        var selected by mutableStateOf<VoiceOption?>(null)
        val defaultLabel = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.voice_default)
        compose.setContent {
            MaterialTheme {
                VoiceSettings(VoiceCatalogState(voices = listOf(voice)), selected?.name, selected?.localeTag,
                    onSelect = { selected = it }, onRefresh = { })
            }
        }
        compose.onNodeWithText(defaultLabel).performClick()
        compose.onNodeWithText("test-ko-voice", substring = true).performClick()
        compose.runOnIdle { assertEquals(voice, selected) }
        compose.onNodeWithText("test-ko-voice", substring = true).performClick()
        compose.onNodeWithText(defaultLabel).performClick()
        compose.runOnIdle { assertNull(selected) }
    }
}
