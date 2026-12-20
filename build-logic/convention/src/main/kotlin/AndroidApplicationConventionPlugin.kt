// SPDX-License-Identifier: GPL-3.0-or-later
import app.cash.licensee.LicenseeExtension
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import lutrin.convention.configureAndroidCommon
import lutrin.convention.configureQuality
import lutrin.convention.libs
import lutrin.convention.permissions.VerifyPermissionsTask
import lutrin.convention.pluginId
import lutrin.convention.release.KEYSTORE_PROPERTIES_FILE
import lutrin.convention.release.SigningResolution
import lutrin.convention.release.parseSigningProperties
import lutrin.convention.release.resolveReleaseSigning
import lutrin.convention.version
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register

/**
 * Convention for the `:app` module: Android application, quality tools, dependency license
 * allow-list (Licensee), forbidden-permission check and release signing (ADR 0035).
 */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply(libs.pluginId("android-application"))
            pluginManager.apply(libs.pluginId("licensee"))
            extensions.configure<ApplicationExtension> {
                configureAndroidCommon(this)
                defaultConfig.targetSdk = libs.version("targetSdk").toInt()
            }
            configureReleaseSigning()
            configureLicensee()
            registerPermissionChecks()
            configureQuality()
        }
    }

    /** Only licenses compatible with GPL v3 and AGPL v3 are accepted (`SPEC.md` §7, ADR 0003). */
    private fun Project.configureLicensee() {
        extensions.configure<LicenseeExtension> {
            ALLOWED_LICENSES.forEach { allow(it) }
        }
    }

    /**
     * Signs the release build when the signing settings are given (environment variables or
     * `keystore.properties`, see `docs/publication.md`); without them the release build stays
     * unsigned, which is what CI checks and reproducible builds use. The values are read at
     * configuration time and never logged.
     */
    private fun Project.configureReleaseSigning() {
        val propertiesFile = rootProject.layout.projectDirectory.file(KEYSTORE_PROPERTIES_FILE)
        val properties = providers.fileContents(propertiesFile).asText.orNull?.let(::parseSigningProperties).orEmpty()
        val resolution = resolveReleaseSigning({ providers.environmentVariable(it).orNull }, properties)
        extensions.configure<ApplicationExtension> {
            when (resolution) {
                SigningResolution.Unsigned -> logger.info(
                    "Release signing not configured: release build left unsigned.",
                )

                is SigningResolution.Incomplete -> {
                    val names = resolution.missing.joinToString { "${it.environmentVariable} (${it.propertyKey})" }
                    throw GradleException(
                        "Release signing is incomplete, missing: $names. Set all four settings or none (docs/publication.md).",
                    )
                }

                is SigningResolution.Signed -> {
                    val signing = resolution.signing
                    val config =
                        signingConfigs.create(RELEASE) {
                            storeFile = rootProject.file(signing.storeFile)
                            storePassword = signing.storePassword
                            keyAlias = signing.keyAlias
                            keyPassword = signing.keyPassword
                        }
                    buildTypes.getByName(RELEASE).signingConfig = config
                }
            }
        }
    }

    private fun Project.registerPermissionChecks() {
        extensions.configure<ApplicationAndroidComponentsExtension> {
            onVariants(selector().withBuildType("release")) { variant ->
                val taskName = "verify${variant.name.replaceFirstChar(Char::titlecase)}Permissions"
                val verify =
                    tasks.register<VerifyPermissionsTask>(taskName) {
                        group = "verification"
                        description = "Fails if the ${variant.name} merged manifest requests a forbidden permission."
                        mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                        report.set(layout.buildDirectory.file("reports/permissions/${variant.name}.txt"))
                    }
                tasks.named("check").configure { dependsOn(verify) }
            }
        }
    }

    private companion object {
        const val RELEASE = "release"
        val ALLOWED_LICENSES = listOf("Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause")
    }
}
