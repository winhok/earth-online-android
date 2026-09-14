plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val signingKeys = listOf("ANDROID_KEYSTORE_PATH", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD")
val signingValues = signingKeys.associateWith { providers.environmentVariable(it).orNull }
val hasSigning = signingValues.values.all { !it.isNullOrBlank() }
require(hasSigning || signingValues.values.all { it.isNullOrBlank() }) { "Supply all four signing environment variables, or none." }

android {
    namespace = "xyz.winhok.earthonline"
    compileSdk = 36
    defaultConfig {
        applicationId = "xyz.winhok.earthonline"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: 2
        versionName = providers.environmentVariable("VERSION_NAME").orNull ?: "1.5.0"
        require(versionCode!! > 0) { "VERSION_CODE must be positive" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    if (hasSigning) {
        signingConfigs.create("production") {
            storeFile = file(signingValues.getValue("ANDROID_KEYSTORE_PATH")!!)
            storePassword = signingValues.getValue("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = signingValues.getValue("ANDROID_KEY_ALIAS")
            keyPassword = signingValues.getValue("ANDROID_KEY_PASSWORD")
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasSigning) signingConfig = signingConfigs.getByName("production")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    lint { abortOnError = true; checkReleaseBuilds = true }
    testOptions { animationsDisabled = true }
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
}

configurations.configureEach {
    if (name.endsWith("AndroidTestRuntimeClasspath")) {
        // Room 2.8.4's schema serializers are compiled against 1.8.1, while
        // an AndroidX SavedState variant constrains the test runtime to 1.7.3.
        resolutionStrategy.force(
            "org.jetbrains.kotlinx:kotlinx-serialization-core:1.11.0",
            "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.11.0",
            "org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0",
            "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.11.0",
        )
    }
}

kotlin { jvmToolchain(17) }
room { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.compose.preview)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
    androidTestImplementation(libs.espresso)
    androidTestImplementation(libs.room.testing)
}

val verifyNarrativeCopy by tasks.registering {
    val guardedSources = files(
        fileTree("src/main/java/xyz/winhok/earthonline") { include("**/*.kt") },
    )
    inputs.files(guardedSources)

    doLast {
        val stringLiteralWithHan = Regex("\"(?:\\\\.|[^\"\\\\])*[\\u3400-\\u9fff](?:\\\\.|[^\"\\\\])*\"")
        val rawStringWithHan = Regex("\"\"\"[\\s\\S]*?[\\u3400-\\u9fff][\\s\\S]*?\"\"\"")
        val violations = guardedSources.files.sortedBy { it.path }.flatMap { source ->
            val text = source.readText()
            val lineViolations = text.lineSequence().mapIndexedNotNull { index, line ->
                if (
                    "narrative-copy-guard: allow-domain-token" !in line &&
                    stringLiteralWithHan.containsMatchIn(line)
                ) {
                    "${source.relativeTo(projectDir)}:${index + 1}"
                } else {
                    null
                }
            }
            val rawViolations = rawStringWithHan.findAll(text).map { match ->
                val line = text.take(match.range.first).count { it == '\n' } + 1
                "${source.relativeTo(projectDir)}:$line"
            }
            (lineViolations + rawViolations).distinct()
        }
        check(violations.isEmpty()) {
            "App-owned Han-script copy must use the narrative catalog; violations: ${violations.joinToString()}"
        }
    }
}

tasks.named("preBuild").configure { dependsOn(verifyNarrativeCopy) }
