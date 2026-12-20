// SPDX-License-Identifier: GPL-3.0-or-later
import lutrin.convention.release.abiSplitsEnabled
import lutrin.convention.release.apkVersionCode
import lutrin.convention.release.bundleVersionCode

plugins {
    alias(libs.plugins.lutrin.android.application)
    alias(libs.plugins.lutrin.android.compose)
    alias(libs.plugins.lutrin.hilt)
    alias(libs.plugins.lutrin.android.robolectric)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.aboutlibraries.android)
}

/**
 * Version of the release (semantic versioning). The version codes derive from it (ADR 0035):
 * the bundle for Google Play gets MAJOR * 100 000 + MINOR * 1 000 + PATCH * 10, each per-ABI APK
 * the same plus its ABI rank (see below). Every upload to Play needs a new version name.
 */
val appVersionName = "1.0.0"

/** Per-ABI APKs, or, when a bundle is requested, one bundle for Play (see abiSplitsEnabled). */
val perAbiApks = abiSplitsEnabled(gradle.startParameter.taskNames)

android {
    namespace = "io.github.myxomatom.lutrin"

    defaultConfig {
        applicationId = "io.github.myxomatom.lutrin"
        versionCode = bundleVersionCode(appVersionName)
        versionName = appVersionName
        // Without splits, dependencies would bring native libraries for other ABIs (x86) into the
        // bundle, and Play would serve them to devices that have no MuPDF library. With splits on,
        // AGP refuses abiFilters: the splits below select the same ABIs. The ABIs are written out
        // (not shared in a list) because Lint only reads literal values (ChromeOsAbiSupport);
        // apkVersionCode fails on an ABI that has no rank.
        if (!perAbiApks) ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // One APK per ABI, each under the 15 MB budget of SPEC.md §3 (the MuPDF native library
    // is most of the size). App bundles for Google Play are split by the store itself, and AGP
    // cannot build a bundle with ABI splits on: they are off when a bundle task is requested.
    splits {
        abi {
            isEnable = perAbiApks
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    // No Google-encrypted dependency metadata in the APK or bundle: F-Droid flags it, and it
    // would make the build harder to reproduce.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildTypes {
        debug {
            // Lets a debug build live next to the published app on the same device.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

// Distinct version codes per ABI, as F-Droid and Google Play require for split APKs (ADR 0035):
// bundle code + ABI rank (1 = armeabi-v7a, 2 = arm64-v8a, 3 = x86_64). The bundle keeps the
// code of defaultConfig, with a last digit of 0, below every APK of the same release.
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.find {
                it.filterType ==
                    com.android.build.api.variant.FilterConfiguration.FilterType.ABI
            }
            if (abi != null) output.versionCode.set(apkVersionCode(appVersionName, abi.identifier))
        }
    }
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

// Third-party licenses shown in « À propos » (E4, ADR 0030): the plugin lists the libraries of the
// release classpath at build time into res/raw/aboutlibraries.json. What Gradle cannot see
// (MuPDF and its native libraries, fonts) is declared by hand in aboutlibraries/.
aboutLibraries {
    // Reproducible builds (F-Droid): no network at build time, so no remote license lookup.
    offlineMode = true
    collect {
        configPath = layout.projectDirectory.dir("aboutlibraries")
        fetchRemoteLicense = false
        fetchRemoteFunding = false
        includePlatform = false
    }
    export {
        prettyPrint = true
        excludeFields.addAll("funding")
    }
}

// Baseline Profile (ADR 0012): generated on a device by the maintainer with
// ./gradlew :app:generateBaselineProfile, then committed under src/release/generated/.
// The build never generates it by itself and works without it.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

/**
 * Build types added by the Baseline Profile plugin for :benchmark: benchmarkRelease
 * (measured, minified like release) and nonMinifiedRelease (profile generation), both
 * profileable, not debuggable and signed with the debug key by the plugin.
 * Only they get the benchmark entry point; the release build never contains it.
 */
val benchmarkBuildTypes = setOf("benchmarkRelease", "nonMinifiedRelease")

/** Copies the large test document of core:testing into the assets of the benchmark builds. */
abstract class CopyBenchmarkDocument : DefaultTask() {
    /** The PDF to bundle. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val document: RegularFileProperty

    /** Asset directory added to the variant; the file lands in its pdfs/ folder. */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    /** Replaces the directory content with the document. */
    @TaskAction
    fun copy() {
        val target = outputDir.get().dir("pdfs").asFile
        target.deleteRecursively()
        target.mkdirs()
        document.get().asFile.copyTo(target.resolve(document.get().asFile.name))
    }
}

val benchmarkDocument =
    tasks.register<CopyBenchmarkDocument>("copyBenchmarkDocument") {
        document.set(rootProject.layout.projectDirectory.file("core/testing/src/main/assets/pdfs/large_600pages.pdf"))
    }

/** Fails if the benchmark entry point reached a manifest it must never be in (ADR 0012). */
@CacheableTask
abstract class VerifyNoBenchmarkEntryPoint : DefaultTask() {
    /** Merged manifest of the release variant. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    /** Written on success, so that the task can be up to date. */
    @get:OutputFile
    abstract val report: RegularFileProperty

    /** Looks for the activity name in the merged manifest. */
    @TaskAction
    fun verify() {
        if ("BenchmarkReaderActivity" in mergedManifest.get().asFile.readText()) {
            throw GradleException("The benchmark entry point must never be part of a release build (ADR 0012).")
        }
        report.get().asFile.writeText("No benchmark entry point.\n")
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val taskName = "verify${variant.name.replaceFirstChar(Char::titlecase)}NoBenchmarkEntryPoint"
        val verify =
            tasks.register<VerifyNoBenchmarkEntryPoint>(taskName) {
                group = "verification"
                description = "Fails if the ${variant.name} merged manifest declares the benchmark entry point."
                mergedManifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
                report.set(layout.buildDirectory.file("reports/benchmark-entry-point/${variant.name}.txt"))
            }
        tasks.named("check").configure { dependsOn(verify) }
    }
    onVariants { variant ->
        if (variant.buildType in benchmarkBuildTypes) {
            variant.sources.kotlin?.addStaticSourceDirectory("src/benchmark/kotlin")
            variant.sources.manifests.addStaticManifestFile("src/benchmark/AndroidManifest.xml")
            variant.sources.assets?.addGeneratedSourceDirectory(benchmarkDocument, CopyBenchmarkDocument::outputDir)
        }
    }
}

dependencies {
    implementation(projects.core.ui)
    implementation(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.core.pdf)
    implementation(projects.feature.library)
    implementation(projects.feature.reader)
    implementation(projects.feature.settings)
    implementation(projects.feature.about)
    implementation(projects.feature.tools)
    implementation(projects.feature.assistant)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Installs the Baseline Profile on devices without Google Play (F-Droid, sideloading).
    implementation(libs.androidx.profileinstaller)
    baselineProfile(projects.benchmark)

    // Leak detection in debug builds only (AGENTS.md §8); never in release.
    debugImplementation(libs.leakcanary.android)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    // The activity tests replace the MuPDF engine, which Robolectric cannot load, with a fake.
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Test PDF files (assets of core:testing), served by the test provider of src/androidTest.
    androidTestImplementation(projects.core.testing)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4.accessibility)
    // Checks the intent of a confirmed external link without starting a browser (ADR 0022).
    androidTestImplementation(libs.androidx.test.espresso.intents)
    // The print dialog of the system is another app: only UiAutomator sees it (ADR 0026).
    androidTestImplementation(libs.androidx.test.uiautomator)
}
