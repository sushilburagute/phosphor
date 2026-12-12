import java.util.Properties
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
val appVersionName = requireNotNull(appVersion.getProperty("versionName")) {
    "version.properties must define versionName"
}
require(Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)").matches(appVersionName)) {
    "versionName must use MAJOR.MINOR.PATCH with no leading zeroes"
}
val appVersionCode = requireNotNull(appVersion.getProperty("versionCode")?.toIntOrNull()) {
    "version.properties must define an integer versionCode"
}
require(appVersionCode in 1..2_100_000_000) { "versionCode must be between 1 and 2100000000" }

val debugRevision = providers.gradleProperty("phosphorDebugRevision").orNull
require(debugRevision == null || debugRevision.matches(Regex("[0-9a-f]{12}"))) {
    "phosphorDebugRevision must be the first 12 lowercase hex digits of the source commit"
}

tasks.register("printVersion") {
    group = "versioning"
    description = "Print the app version for release tooling."
    doLast { println(appVersionName) }
}

android {
    namespace = "dev.sush.phosphor"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.sush.phosphor"
        minSdk = 27
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Release signing comes from the environment or ~/.gradle/gradle.properties; no keys live
    // in this repository. Without them, assembleRelease produces an unsigned APK.
    val keystore = providers.gradleProperty("PHOSPHOR_KEYSTORE").orElse(providers.environmentVariable("PHOSPHOR_KEYSTORE")).orNull
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = providers.gradleProperty("PHOSPHOR_KEYSTORE_PASSWORD").orElse(providers.environmentVariable("PHOSPHOR_KEYSTORE_PASSWORD")).orNull
            keyAlias = providers.gradleProperty("PHOSPHOR_KEY_ALIAS").orElse(providers.environmentVariable("PHOSPHOR_KEY_ALIAS")).orNull
            keyPassword = providers.gradleProperty("PHOSPHOR_KEY_PASSWORD").orElse(providers.environmentVariable("PHOSPHOR_KEY_PASSWORD")).orNull
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            if (debugRevision != null) versionNameSuffix = "+g$debugRevision"
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    if (providers.gradleProperty("performance").orNull == "true") {
        buildTypes.create("benchmark") {
            initWith(buildTypes.getByName("release"))
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    if (providers.gradleProperty("phosphorBeta").orNull == "true") {
        buildTypes.getByName("release") {
            applicationIdSuffix = ".beta"
            versionNameSuffix = "-beta"
        }
    }
    androidComponents.onVariants { variant ->
        variant.resValues.put(variant.makeResValueKey("string", "shortcut_package"),
            variant.applicationId.map { com.android.build.api.variant.ResValue(it, "Installed application ID") })
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.inputs.property("previews", providers.environmentVariable("PHOSPHOR_PREVIEWS").orElse("0"))
            it.inputs.property("reel", providers.environmentVariable("PHOSPHOR_REEL").orElse("0"))
        }
    }
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

// Check the Android artifacts that ship in the APK, independent of host OS and SDK tooling.
tasks.register("verifyRuntimeDependencies") {
    group = "verification"
    val manifest = rootProject.file("gradle/release-runtime.sha256")
    val refresh = providers.gradleProperty("refreshRuntimeChecksums")
    val runtime = configurations.named("releaseRuntimeClasspath")
    doLast {
        val lines = runtime.get().incoming.artifacts.artifacts.map { artifact ->
            val digest = MessageDigest.getInstance("SHA-256").digest(artifact.file.readBytes())
            val hash = digest.joinToString("") { "%02x".format(it) }
            "$hash  ${artifact.id.componentIdentifier.displayName}/${artifact.file.name}"
        }.sorted()
        check(lines.isNotEmpty())
        if (refresh.orNull == "true") manifest.writeText(lines.joinToString("\n", postfix = "\n"))
        check(manifest.readLines() == lines) {
            "Release dependency checksums changed. Review the dependency diff before refreshing the manifest."
        }
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
}
