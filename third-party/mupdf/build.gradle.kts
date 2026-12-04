// SPDX-License-Identifier: GPL-3.0-or-later
//
// MuPDF (Artifex, AGPL-3.0-or-later), built from the pinned Git submodule libmupdf/ (ADR 0001,
// ADR 0007). Third-party code: our quality rules (ktlint, detekt, Lint, Kover, Dokka) do not
// apply here. Only core:pdf may depend on this module.
plugins {
    alias(libs.plugins.android.library)
    // Registers generateMupdfResources (ADR 0013).
    alias(libs.plugins.lutrin.mupdf)
}

val mupdfDir = layout.projectDirectory.dir("libmupdf")
val buildJobs = Runtime.getRuntime().availableProcessors()
val hostOs = providers.systemProperty("os.name").get()
val isWindowsHost = hostOs.startsWith("Windows")

// The desktop JNI library is only built on Linux (ADR 0013); core:pdf reads this flag.
val isHostJniSupported = hostOs.startsWith("Linux")

// Size of MuPDF's store, its cache of decoded images, fonts and glyphs shared by every document
// (ADR 0034): 64 MiB instead of the 256 MiB of FZ_STORE_DEFAULT, counted with the bitmap cache of
// ADR 0008 in the memory budget of the reader. The same value goes to the desktop library of the
// JVM tests (build-host-jni.sh). The store also shrinks on onTrimMemory (PdfEngine.trimMemory).
val mupdfStoreSizeBytes = 64L shl 20

// Fonts (ADR 0025): Artifex's Android.mk, left unchanged, sets TOFU_NOTO, TOFU_CJK and TOFU_SIL,
// so no fallback font is compiled. CJK text whose font is not embedded in the PDF is drawn with
// the device's CJK fonts (androidfonts.c reads /system/fonts), and with boxes on a device
// without any. Keep MUPDF_EMBEDDED_RESOURCES (build-logic) and build-host-jni.sh in sync.

android {
    namespace = "io.github.myxomatom.lutrin.thirdparty.mupdf"
    compileSdk {
        version =
            release(libs.versions.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            ndkBuild {
                arguments += "-j$buildJobs"
                // No hyphenation: the patterns (hyph-all.zip) are not embedded and the hyphenator is
                // compiled out, so that no symbol points to a resource that is absent. Lutrin does
                // not lay out HTML or EPUB, the only use of the patterns (ADR 0030). Artifex's
                // Android.mk is left unchanged: it passes this variable to every library it builds.
                // Artifex's Android.mk passes this variable to every library it builds, and so the
                // store size to the JNI library (platform/java/jni/context.c, FZ_JAVA_STORE_SIZE).
                arguments += "MUPDF_EXTRA_CFLAGS=-DFZ_ENABLE_HYPHEN=0 -DFZ_JAVA_STORE_SIZE=$mupdfStoreSizeBytes"
                // Windows limits a command line to 32 767 characters; the archive command of
                // libmupdf_core.a lists hundreds of objects by absolute path and fails with
                // "make (e=87)". Short commands pass the object lists through response files.
                if (isWindowsHost) {
                    arguments += "APP_SHORT_COMMANDS=true"
                }
            }
        }
    }

    sourceSets {
        named("main") {
            // Java bindings ("fitz") shipped with MuPDF; the JNI side is in platform/java/mupdf_native.c.
            java.directories.add(mupdfDir.dir("platform/java/src").asFile.path)
        }
    }

    externalNativeBuild {
        ndkBuild {
            path = mupdfDir.file("platform/java/Android.mk").asFile
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The submodule must be checked out at the version declared in libs.versions.toml: the app
// publishes the exact MuPDF version it ships (AGPL, SPEC.md §7).
val verifyMupdfVersion =
    tasks.register("verifyMupdfVersion") {
        description = "Fails if the MuPDF submodule is not at the version of libs.versions.toml."
        val versionHeader = mupdfDir.file("include/mupdf/fitz/version.h")
        val expected = libs.versions.mupdf.get()
        inputs.file(versionHeader)
        inputs.property("expected", expected)
        doLast {
            val found = Regex("#define FZ_VERSION \"([^\"]+)\"").find(versionHeader.asFile.readText())?.groupValues?.get(1)
            check(found == expected) {
                "MuPDF submodule is at version $found, expected $expected. Run ./scripts/init-mupdf.sh, or update both."
            }
        }
    }

// MuPDF embeds its fonts as generated C sources (libmupdf/generated/); the hyphenation patterns
// are compiled out (-DFZ_ENABLE_HYPHEN=0 above, ADR 0030).
// Written by a Gradle task of build-logic instead of `make generate`, so that the build needs
// neither make nor bash (ADR 0013).
val generateMupdfResources = tasks.named("generateMupdfResources")
tasks.named("preBuild") { dependsOn(generateMupdfResources, verifyMupdfVersion) }

// Desktop (Linux x86_64) build of the same JNI library, so that core:pdf can test the engine
// on the JVM without an emulator. Linux only: elsewhere the task is skipped, and so are the
// engine JVM tests of core:pdf; the CI (Linux) always runs them (ADR 0013).
val hostJniDir = layout.buildDirectory.dir("host-jni")
val buildMupdfHostJni =
    tasks.register<Exec>("buildMupdfHostJni") {
        description = "Builds libmupdf_java64.so for the build machine (Linux only), used by JVM unit tests."
        val supported = isHostJniSupported
        onlyIf("the host JNI library is only built on Linux (ADR 0013)") { task ->
            supported.also {
                if (!it) {
                    task.logger.warn(
                        "Skipping ${task.path}: the desktop MuPDF library is only built on Linux. " +
                            "The engine JVM tests of core:pdf are skipped too; the CI runs them (ADR 0013).",
                    )
                }
            }
        }
        dependsOn(generateMupdfResources, verifyMupdfVersion)
        inputs.file("build-host-jni.sh")
        inputs.dir(mupdfDir.dir("source"))
        inputs.dir(mupdfDir.dir("include"))
        inputs.file(mupdfDir.file("platform/java/mupdf_native.c"))
        outputs.dir(hostJniDir)
        environment("JAVA_HOME", providers.systemProperty("java.home").get())
        inputs.property("storeSizeBytes", mupdfStoreSizeBytes)
        commandLine(
            "sh",
            "build-host-jni.sh",
            hostJniDir.get().asFile.absolutePath,
            buildJobs.toString(),
            mupdfStoreSizeBytes.toString(),
        )
    }

/** Directory containing the host JNI library, for `java.library.path` in tests. */
extra["hostJniDir"] = hostJniDir
extra["buildMupdfHostJni"] = buildMupdfHostJni

/** Whether the host JNI library can be built here (Linux); otherwise the engine JVM tests are skipped. */
extra["isHostJniSupported"] = isHostJniSupported

// Third-party sources: audited upstream, not by our Lint configuration.
tasks.matching { it.name.startsWith("lint") }.configureEach { enabled = false }
