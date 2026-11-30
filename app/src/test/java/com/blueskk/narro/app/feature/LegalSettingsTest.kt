package com.blueskk.narro.app.feature

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegalSettingsTest {
    @Test
    fun settingsProvidesPrivacyAndOpenSourceMenus() {
        val appSource = projectFile(
            "src/main/java/com/blueskk/narro/app/feature/NarroApp.kt",
        ).readText()

        assertTrue(appSource.contains("Destination.PRIVACY_POLICY"))
        assertTrue(appSource.contains("Destination.OPEN_SOURCE_LICENSES"))
        assertTrue(appSource.contains("R.raw.privacy_policy"))
        assertTrue(appSource.contains("R.raw.open_source_licenses"))
    }

    @Test
    fun privacyPolicyDescribesActualDataFlowsWithoutPlaceholderContact() {
        val policy = projectFile("src/main/res/raw-ko/privacy_policy.txt").readText()

        assertTrue(policy.contains("개발자가 운영하는 서버로 사용자의 문서나 앱 사용 정보를 전송하지 않습니다"))
        assertTrue(policy.contains("Android 기기 백업"))
        assertTrue(policy.contains("PIN의 원문은 저장하지 않습니다"))
        assertTrue(policy.contains("Google Play 스토어의 Narro 앱 페이지에 표시된 개발자 연락처"))
        assertFalse(policy.contains("Ko-fi"))
        assertFalse(policy.contains("example.com"))
    }

    @Test
    fun openSourceNoticeIncludesLicenseTexts() {
        val notices = projectFile("src/main/res/raw/open_source_licenses.txt").readText().replace("\r\n", "\n")

        assertTrue(notices.contains("Kotlin Standard Library 2.2.10"))
        assertTrue(notices.contains("AndroidX Compose UI 1.11.3"))
        assertTrue(notices.contains("Apache License\nVersion 2.0"))
        assertTrue(notices.contains("BSD 3-Clause License"))
        assertTrue(notices.contains("Redistribution and use in source and binary forms"))
    }

    private fun projectFile(relativePath: String): File {
        val workingDirectory = File(System.getProperty("user.dir") ?: error("user.dir is unavailable"))
        return sequenceOf(
            File(workingDirectory, relativePath),
            File(workingDirectory, "app/$relativePath"),
        ).first { it.isFile }
    }
}
