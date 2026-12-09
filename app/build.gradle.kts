import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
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
    namespace = "io.github.tomiwu.callfilter"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.tomiwu.callfilter"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"
        buildConfigField("String", "TELEGRAM_BOT_TOKEN", quoted(localSetting("telegramBotToken-callfilter")))
        buildConfigField("String", "TELEGRAM_CHAT_ID", quoted(localSetting("telegramChatId-callfilter")))
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // These checks change when a new tool version comes out. They make the gate unstable.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":screening"))
    implementation(libs.arrow.core)
    implementation(libs.androidx.annotation)
    implementation(libs.vosk.android)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
