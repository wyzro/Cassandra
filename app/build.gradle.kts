import java.time.Duration

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.kover)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

fun signingValue(environmentName: String, propertyName: String): String? =
    System.getenv(environmentName)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("ANDROID_KEYSTORE_FILE", "storeFile")
val releaseStorePassword = signingValue("ANDROID_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("ANDROID_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("ANDROID_KEY_PASSWORD", "keyPassword")
val releaseSigningValues = linkedMapOf(
    "storeFile (ANDROID_KEYSTORE_FILE)" to releaseStoreFile,
    "storePassword (ANDROID_KEYSTORE_PASSWORD)" to releaseStorePassword,
    "keyAlias (ANDROID_KEY_ALIAS)" to releaseKeyAlias,
    "keyPassword (ANDROID_KEY_PASSWORD)" to releaseKeyPassword,
)
val releaseSigningConfigured = releaseSigningValues.values.all { it != null }
val releaseSigningStarted = keystorePropertiesFile.exists() ||
    releaseSigningValues.values.any { it != null }
if (releaseSigningStarted && !releaseSigningConfigured) {
    val missing = releaseSigningValues.filterValues { it == null }.keys.joinToString(", ")
    throw GradleException(
        "Release signing is partially configured: missing $missing. " +
            "Set all four values in keystore.properties or through the " +
            "ANDROID_KEYSTORE_FILE, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, and " +
            "ANDROID_KEY_PASSWORD environment variables, or remove the partial configuration.",
    )
}

val allowUnsignedRelease = providers.gradleProperty("allowUnsignedRelease")
    .map { it.toBoolean() }
    .orElse(false)
    .get()
val runningInCi = listOf("CI", "GITHUB_ACTIONS").any { name ->
    System.getenv(name)?.let { it.isNotBlank() && !it.equals("false", ignoreCase = true) } == true
}
val releasePackagingError: String? = when {
    releaseSigningConfigured && !file(requireNotNull(releaseStoreFile)).exists() ->
        "Release signing keystore file does not exist: $releaseStoreFile. " +
            "Check the storeFile value in keystore.properties or ANDROID_KEYSTORE_FILE."
    !releaseSigningConfigured && !runningInCi && !allowUnsignedRelease ->
        "Release signing is not configured, so this build would produce an unsigned " +
            "release artifact. Configure signing in keystore.properties (storeFile, " +
            "storePassword, keyAlias, keyPassword) or through the ANDROID_KEYSTORE_FILE, " +
            "ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, and ANDROID_KEY_PASSWORD " +
            "environment variables. To build unsigned intentionally, " +
            "pass -PallowUnsignedRelease=true."
    else -> null
}
val releasePackagingTaskPattern =
    Regex("^(assemble|bundle)$|^(assemble|bundle|package)([A-Z].*)?(Release|ReleaseBundle)$|^signReleaseBundle$")
val requestedReleasePackaging = gradle.startParameter.taskNames.any { taskName ->
    releasePackagingTaskPattern.matches(taskName.substringAfterLast(':'))
}
if (requestedReleasePackaging) {
    releasePackagingError?.let { throw GradleException(it) }
}

android {
    namespace = "com.wyzro.cassandra"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.wyzro.cassandra"
        minSdk = 24
        targetSdk = 37
        versionCode = 8
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(requireNotNull(releaseStoreFile))
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
            isShrinkResources = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
            )
        }
        jniLibs {
            // The download engine payload ships executables and archives
            // as native libraries and reads them as files from the native
            // library directory, so they must be extracted at install.
            useLegacyPackaging = true
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        baseline = file("lint-baseline.xml")
        // Warnings fail the build once a baseline records the existing
        // findings; generate it with the lint baseline workflow.
        warningsAsErrors = file("lint-baseline.xml").exists()
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

// Backstop for abbreviated or indirect task requests (for example `build`)
// that the requested-task check above cannot see. CI, signed builds, and
// explicit unsigned builds leave releasePackagingError null and are unaffected.
releasePackagingError?.let { error ->
    tasks.matching { task -> releasePackagingTaskPattern.matches(task.name) }
        .configureEach {
            doFirst { throw GradleException(error) }
        }
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    // CI runs screenshot verification only for UI changes; other code
    // changes run the unit suite without the screenshot classes.
    if (project.hasProperty("excludeScreenshotTests")) {
        exclude("**/*ScreenshotTest.class")
    }
    // A hung test must fail the job, not consume the whole timeout.
    timeout.set(Duration.ofMinutes(6))
    testLogging {
        events("started", "failed", "skipped")
    }
    listOf(
        "http.proxyHost",
        "http.proxyPort",
        "http.proxyUser",
        "http.proxyPassword",
        "https.proxyHost",
        "https.proxyPort",
        "https.proxyUser",
        "https.proxyPassword",
        "http.nonProxyHosts",
        "https.nonProxyHosts",
    ).forEach { key ->
        System.getProperty(key)?.let { value ->
            systemProperty(key, value)
        }
    }
    // Google-hosted Maven Central mirror: the canonical host
    // rate-limits CI runners fetching Robolectric runtime artifacts.
    systemProperty(
        "robolectric.dependency.repo.url",
        "https://maven-central.storage-download.googleapis.com/maven2",
    )
}

kotlin {
    // Build with JDK 21 while keeping the bytecode target at 17.
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
        )
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:domain"))
    implementation(project(":core:data"))
    implementation(project(":core:security"))
    implementation(project(":core:engine"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.documentfile)
    implementation(libs.coil.compose)
    // Coil loads the OkHttp network fetcher through service registration; no direct import.
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    constraints {
        implementation(libs.kotlin.stdlib)
        implementation(libs.jackson.databind)
        implementation(libs.jackson.core)
        implementation(libs.jackson.annotations)
        implementation(libs.commons.io)
        implementation(libs.commons.compress)
    }

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test.manifest)
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    baseline = rootProject.file("config/detekt/baseline-app.xml")
}

tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    jvmTarget.set("17")
}

tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>().configureEach {
    jvmTarget.set("17")
}

ktlint {
    version.set(libs.versions.ktlint.get())
    android.set(true)
    baseline.set(rootProject.file("config/ktlint/baseline-app.xml"))
}
