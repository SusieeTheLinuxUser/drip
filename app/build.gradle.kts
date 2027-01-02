plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val releaseStore = System.getenv("ANDROID_KEYSTORE_PATH")
val releasePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseAlias = System.getenv("ANDROID_KEY_ALIAS")
val canSignRelease = listOf(releaseStore, releasePassword, releaseAlias).all { !it.isNullOrBlank() }

android {
    namespace = "io.github.susieethelinuxuser.drip"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.susieethelinuxuser.drip"
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "0.5.0"
    }

    dependenciesInfo { includeInApk = false }
    if (canSignRelease) {
        signingConfigs.create("production") {
            storeFile = file(requireNotNull(releaseStore))
            storePassword = releasePassword
            keyPassword = storePassword
            keyAlias = releaseAlias
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            signingConfig = signingConfigs.findByName("production")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // The release build with a local debug signature: for speed checks and trying the app out.
        create("fast") {
            initWith(getByName("release"))
            applicationIdSuffix = ".fast"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    buildFeatures { compose = true }
    // The licence texts are shown inside the app too.
    sourceSets.named("main") { assets.directories += "$rootDir/licenses" }
    sourceSets.named("test") { resources.directories += "schemas" }
    testOptions { unitTests.isIncludeAndroidResources = true }
    androidResources { generateLocaleConfig = true }
    lint {
        warningsAsErrors = true
        // New library versions should not turn an unrelated pull request red.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin { jvmToolchain(17) }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
}

// Fails the build if any library sneaks a network permission into the final app.
abstract class CheckNoInternet : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @TaskAction
    fun check() {
        val text = manifest.get().asFile.readText()
        val banned = listOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE")
            .filter { it in text }
        if (banned.isNotEmpty()) throw GradleException("Drip must stay offline, but the merged manifest has: $banned")
        logger.lifecycle("No network permission in the merged manifest.")
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val task = tasks.register<CheckNoInternet>("check${name}NoInternet") {
            manifest = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
        }
        // Also before an APK is finished, not only in CI.
        tasks.named { it == "check" || it == "assemble$name" }.configureEach { dependsOn(task) }
    }
}

// Keep manifest checks available to PRs, but never package an unsigned release.
if (!canSignRelease) {
    tasks.matching { it.name == "packageRelease" || it.name == "packageReleaseBundle" }.configureEach {
        doFirst { error("Release signing requires ANDROID_KEYSTORE_PATH, ANDROID_KEYSTORE_PASSWORD and ANDROID_KEY_ALIAS. Use assembleFast for local testing.") }
    }
}
