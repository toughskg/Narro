import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
}

val koFiUrl = providers.gradleProperty("NARRO_KO_FI_URL").orNull.orEmpty()
val narroVersionName = "0.1.3"
val versionedDebugApkName = "Narro-v$narroVersionName-debug.apk"
val uploadKeyProperties = Properties().apply {
    val source = rootProject.file("keystore.properties")
    if (source.isFile) source.inputStream().use { load(it) }
}
fun uploadKeyValue(property: String, environment: String): String? =
    providers.gradleProperty(environment).orNull
        ?: providers.environmentVariable(environment).orNull
        ?: uploadKeyProperties.getProperty(property)

val uploadStoreFile = uploadKeyValue("storeFile", "NARRO_UPLOAD_STORE_FILE")
val uploadStorePassword = uploadKeyValue("storePassword", "NARRO_UPLOAD_STORE_PASSWORD")
val uploadKeyAlias = uploadKeyValue("keyAlias", "NARRO_UPLOAD_KEY_ALIAS")
val uploadKeyPassword = uploadKeyValue("keyPassword", "NARRO_UPLOAD_KEY_PASSWORD")
val uploadKeyValues = listOf(uploadStoreFile, uploadStorePassword, uploadKeyAlias, uploadKeyPassword)
val releaseSigningConfigured = uploadKeyValues.all { !it.isNullOrBlank() }
require(uploadKeyValues.none { !it.isNullOrBlank() } || releaseSigningConfigured) {
    "Release signing is incomplete. Configure all four upload key values in keystore.properties or NARRO_UPLOAD_* variables."
}

android {
    namespace = "com.blueskk.narro.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.blueskk.narro.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = narroVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField(
            "String",
            "KO_FI_URL",
            "\"${koFiUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
        buildConfigField("boolean", "SUPPORT_ENABLED", "false")
    }

    androidResources.localeFilters += listOf(
        "ko",
        "en",
        "b+es+419",
        "pt-rBR",
        "hi",
        "in",
        "de",
        "fr",
        "ja",
        "ar",
    )

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = rootProject.file(requireNotNull(uploadStoreFile))
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isDebuggable = false
            if (releaseSigningConfigured) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

val copyVersionedDebugApk = tasks.register<Copy>("copyVersionedDebugApk") {
    from(layout.buildDirectory.file("outputs/apk/debug/app-debug.apk"))
    into(layout.buildDirectory.dir("outputs/verification"))
    rename("app-debug.apk", versionedDebugApkName)
}

tasks.register<Copy>("preparePlayBundle") {
    description = "Builds and copies the release AAB; the filename states whether upload signing is configured."
    group = "build"
    dependsOn("bundleRelease")
    from(layout.buildDirectory.file("outputs/bundle/release/app-release.aab"))
    into(layout.buildDirectory.dir("outputs/verification"))
    rename("app-release.aab", "Narro-v$narroVersionName-release${if (releaseSigningConfigured) "" else "-unsigned"}.aab")
}

tasks.configureEach {
    if (name == "assembleDebug") {
        finalizedBy(copyVersionedDebugApk)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.nio)
    implementation(libs.mime4j.core)
    implementation(libs.jsoup)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.media)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
