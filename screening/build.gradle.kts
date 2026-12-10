import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    jacoco
}

android {
    namespace = "io.github.tomiwu.callfilter.screening"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // The Android edge types can run in a unit test with a fake Context. Platform calls return defaults.
        unitTests.isReturnDefaultValues = true
    }

    sourceSets {
        // The unit tests read the model file and golden.tsv that scripts/ml/export.py writes (issue #63).
        getByName("test").resources.directories.add(rootProject.file("scripts/ml/model").path)
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // These checks change when a new tool version comes out. They make the gate unstable.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

// Copies only the model file into the app assets. golden.tsv and report.md of scripts/ml/model stay out of the APK.
abstract class CopyNgramModel : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val model: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        model.get().asFile.copyTo(outputDir.get().file("callerclf.bin").asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val copyModel =
            tasks.register<CopyNgramModel>("copyNgramModel${variant.name.replaceFirstChar { it.uppercase() }}") {
                model.set(rootProject.layout.projectDirectory.file("scripts/ml/model/callerclf.bin"))
            }
        variant.sources.assets?.addGeneratedSourceDirectory(copyModel, CopyNgramModel::outputDir)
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
    implementation(libs.arrow.core)
    implementation(libs.vosk.android)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

jacoco {
    toolVersion = libs.versions.jacoco.get()
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

// The CRAP gate reads screening/build/reports/jacoco/test/jacocoTestReport.xml, as for :core.
val jacocoTestReport =
    tasks.register<JacocoReport>("jacocoTestReport") {
        dependsOn("testDebugUnitTest")
        val debugClasses = layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes")
        classDirectories.setFrom(
            fileTree(debugClasses) { exclude("**/R.class", "**/R$*.class", "**/BuildConfig.class") },
        )
        sourceDirectories.setFrom(layout.projectDirectory.dir("src/main/kotlin"))
        executionData.setFrom(layout.buildDirectory.file("jacoco/testDebugUnitTest.exec"))
        reports {
            xml.required.set(true)
            xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/test/jacocoTestReport.xml"))
            html.required.set(false)
            csv.required.set(false)
        }
    }

tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    finalizedBy(jacocoTestReport)
}
