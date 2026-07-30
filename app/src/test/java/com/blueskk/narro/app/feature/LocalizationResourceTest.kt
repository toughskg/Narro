package com.blueskk.narro.app.feature

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizationResourceTest {
    private val localizedResourceDirs = listOf(
        "values-ko",
        "values-b+es+419",
        "values-pt-rBR",
        "values-hi",
        "values-in",
        "values-de",
        "values-fr",
        "values-ja",
        "values-ar",
    )

    private val privacyResourceDirs = listOf(
        "raw",
        "raw-ko",
        "raw-b+es+419",
        "raw-pt-rBR",
        "raw-hi",
        "raw-in",
        "raw-de",
        "raw-fr",
        "raw-ja",
        "raw-ar",
    )

    private val disabledSupportResources = setOf(
        "support_narro",
        "support_narro_summary",
        "support_headline",
        "support_description",
        "support_emotional_copy",
        "support_light_title",
        "support_light_summary",
        "support_warm_title",
        "support_warm_summary",
        "support_strong_title",
        "support_strong_summary",
        "support_equal_features",
        "support_no_benefits",
        "support_external_payment",
        "support_optional",
        "support_confirm_title",
        "open_ko_fi",
        "msg_056",
        "alt_041",
        "alt_042",
        "err_061",
    )

    @Test
    fun androidExposesExactlyTheTenProductLanguages() {
        val localeConfig = projectFile("src/main/res/xml/locales_config.xml").readText()
        val configuredLocales = Regex("""<locale android:name="([^"]+)"\s*/>""")
            .findAll(localeConfig)
            .map { it.groupValues[1] }
            .toList()

        assertEquals(
            listOf("ko", "en", "es-419", "pt-BR", "hi", "id", "de", "fr", "ja", "ar"),
            configuredLocales,
        )
        assertTrue(projectFile("src/main/AndroidManifest.xml").readText().contains("""android:supportsRtl="true""""))
    }

    @Test
    fun everyEnabledScreenStringIsLocalized() {
        val base = projectFile("src/main/res/values/strings.xml").readText()
        val requiredNames = resourceNames(base) - disabledSupportResources
        assertFalse(Regex("[가-힣]").containsMatchIn(base))

        localizedResourceDirs.forEach { directory ->
            val localized = projectFile("src/main/res/$directory/strings.xml").readText()
            val missing = requiredNames - resourceNames(localized)
            assertTrue("$directory is missing $missing", missing.isEmpty())
        }
    }

    @Test
    fun everyLanguageHasAnOfflinePrivacyPolicy() {
        privacyResourceDirs.forEach { directory ->
            val policy = projectFile("src/main/res/$directory/privacy_policy.txt").readText()
            assertTrue("$directory privacy policy is unexpectedly short", policy.length > 1_000)
            assertFalse("$directory privacy policy still mentions disabled support", policy.contains("Ko-fi"))
        }
    }

    private fun resourceNames(xml: String): Set<String> =
        Regex("""<(?:string|plurals) name="([^"]+)"""")
            .findAll(xml)
            .map { it.groupValues[1] }
            .toSet()

    private fun projectFile(relativePath: String): File {
        val workingDirectory = File(System.getProperty("user.dir") ?: error("user.dir is unavailable"))
        return sequenceOf(
            File(workingDirectory, relativePath),
            File(workingDirectory, "app/$relativePath"),
        ).first { it.isFile }
    }
}
