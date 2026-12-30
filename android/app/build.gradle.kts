import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
}

/** Texts, licences and trusted certificates come from the iOS app, so both always say the same. */
abstract class ShareResources @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val shared: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val overrides: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val script: RegularFileProperty
    @get:OutputDirectory abstract val resources: DirectoryProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction
    fun run() {
        exec.exec {
            commandLine(
                "python3", script.get().asFile, shared.get().asFile, overrides.get().asFile,
                resources.get().asFile, assets.get().asFile,
            )
        }
    }
}

val shareResources = tasks.register<ShareResources>("shareResources") {
    shared = rootProject.file("../App/Resources")
    overrides = rootProject.file("../shared/strings.json")
    script = rootProject.file("../scripts/android_resources.py")
}

android {
    namespace = "io.github.starglower.meowersip"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "io.github.starglower.meowersip"
        minSdk = 34
        // 37 asks for a permission before talking to a server on the local network.
        targetSdk = 36
        // GitHub builds replace both, so each build installs as an update.
        versionCode = providers.gradleProperty("meowerBuild").map(String::toInt).getOrElse(1)
        versionName = providers.gradleProperty("meowerVersion").getOrElse("2.0.0")
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        create("release") {
            val store = providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull
            if (store != null) {
                storeFile = file(store)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
                keyAlias = "meower"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
                ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Everything that the desktop app does the same way.
    sourceSets["main"].kotlin.directories.add("../../shared/src")
    sourceSets["test"].kotlin.directories.add("../../shared/test")

    // Built by engine/build.sh android.
    sourceSets["main"].jniLibs.directories.add("../../engine/build/jniLibs")

    lint {
        abortOnError = true
        // Newer versions are taken on purpose, not because a build says so.
        disable += listOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "OldTargetApi")
        // The shared catalog also has texts only the iPhone app shows.
        disable += "UnusedResources"
    }
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(shareResources, ShareResources::resources)
        variant.sources.assets?.addGeneratedSourceDirectory(shareResources, ShareResources::assets)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.androidx.core)
    implementation(libs.androidx.telecom)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.camera)
    implementation(libs.androidx.camera.view)
    implementation(libs.coroutines)
    implementation(libs.serialization)
    implementation(libs.zxing)
    implementation(libs.backdrop)
    testImplementation(libs.junit)
}
