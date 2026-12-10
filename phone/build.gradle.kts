// SPDX-License-Identifier: GPL-3.0-only
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
}

// Telegram settings come from the environment or from the gitignored local.properties.
// The secret name is telegramBotToken-callfilter. Never commit a value. CI sets none.
fun localSetting(name: String): String {
    val local = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { local.load(it) }
    return providers.environmentVariable(name).orNull ?: local.getProperty(name, "")
}

fun quoted(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    // The namespace stays as upstream. It keeps the R class and the package of the code.
    namespace = "org.fossify.phone"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.tomiwu.callfilter"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "0.2.0"
        buildConfigField("String", "TELEGRAM_BOT_TOKEN", quoted(localSetting("telegramBotToken-callfilter")))
        buildConfigField("String", "TELEGRAM_CHAT_ID", quoted(localSetting("telegramChatId-callfilter")))
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    testOptions {
        // The intent spec tests use only plain Kotlin types. Platform calls return defaults.
        unitTests.isReturnDefaultValues = true
    }

    sourceSets {
        getByName("main").java.directories.add("src/main/kotlin")
        // The Vosk model is in src/main/assets. It is git-ignored: scripts/fetch_vosk_model.sh puts it there.
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    dependenciesInfo {
        includeInApk = false
    }

    androidResources {
        @Suppress("UnstableApiUsage")
        generateLocaleConfig = true
    }

    lint {
        // Upstream findings are in lint-baseline.xml. A new finding fails the gate.
        // Do not edit the baseline by hand. Delete it and run :phone:lintDebug once to regenerate it.
        checkReleaseBuilds = false
        abortOnError = true
        warningsAsErrors = true
        baseline = file("lint-baseline.xml")
        // These checks change when a new tool version comes out. They make the gate unstable.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":screening"))
    implementation(libs.fossify.commons)
    implementation(libs.indicator.fast.scroll)
    implementation(libs.autofit.text.view)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.eventbus)
    implementation(libs.libphonenumber)
    implementation(libs.geocoder)
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
