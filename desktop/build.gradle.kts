import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.jvm)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
    alias(libs.plugins.compose.desktop)
}

val appVersion = providers.gradleProperty("meowerVersion").getOrElse("2.1.0")
val appBuild = providers.gradleProperty("meowerBuild").getOrElse("1")
val shared = file("../App/Resources")
val generated = layout.buildDirectory.dir("generated")

/** Texts and licences come from the iOS app, so that all apps say the same. */
val shareResources = tasks.register<Exec>("shareResources") {
    val script = file("../scripts/desktop_resources.py")
    inputs.dir(shared)
    inputs.files(script, "../scripts/android_resources.py", "../shared/strings.json", "strings.json")
    outputs.dir(generated.map { it.dir("texts") })
    val out = generated.get().dir("texts").asFile
    val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    commandLine(python, "-X", "utf8", script, shared, "../shared/strings.json", "strings.json", "$out/kotlin", "$out/resources")
}

val writeVersion = tasks.register("writeVersion") {
    val out = generated.map { it.file("version/BuildConfig.kt") }
    val text = """
        package io.github.starglower.meowersip

        object BuildConfig {
            const val VERSION_NAME = "$appVersion"
            const val VERSION_CODE = $appBuild
        }
    """.trimIndent() + "\n"
    inputs.property("text", text)
    outputs.file(out)
    doLast { out.get().asFile.writeText(text) }
}

/** What lies next to the app as files: the engine for this system, and the trusted certificates. */
val system = System.getProperty("os.name").lowercase().let {
    if ("windows" in it) "windows" else if ("mac" in it) "macos" else "linux"
}
val bundled = tasks.register<Sync>("bundled") {
    from("../engine/build/desktop/$system") { into("common") }
    from(shared.resolve("cacert.pem")) { into("common") }
    into(layout.buildDirectory.dir("bundled"))
}

sourceSets.main {
    kotlin.srcDirs("src", "../shared/src")
    kotlin.srcDir(shareResources.map { it.outputs.files.singleFile.resolve("kotlin") })
    kotlin.srcDir(writeVersion.map { it.outputs.files.singleFile.parentFile })
    resources.srcDir(shareResources.map { it.outputs.files.singleFile.resolve("resources") })
}
sourceSets.test { kotlin.srcDirs("../shared/test", "test") }

tasks.processResources {
    from("licenses", "icons/meower.png", "../android/app/src/main/res/drawable-nodpi/creator.webp")
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_21 }
}
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(libs.desktop.material3)
    implementation(libs.desktop.icons)
    implementation(libs.desktop.lifecycle)
    implementation(libs.coroutines.swing)
    implementation(libs.serialization)
    implementation(libs.zxing)
    implementation(libs.backdrop)
    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "io.github.starglower.meowersip.MainKt"
        jvmArgs += listOf("-Xmx512m", "-Dfile.encoding=UTF-8", "--enable-native-access=ALL-UNNAMED")
        buildTypes.release.proguard.isEnabled = false

        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Deb, TargetFormat.Dmg)
            packageName = "Meower SIP"
            // Installers only take numbers with three parts.
            packageVersion = appVersion.split('.').let { (it + listOf("0", "0")).take(3) }.joinToString(".") { it.filter(Char::isDigit).ifEmpty { "0" } }
            description = "A free, open-source phone app for FreePBX"
            vendor = "star-glower"
            copyright = "star-glower, Apache-2.0"
            licenseFile = file("../LICENSE")
            appResourcesRootDir = layout.dir(bundled.map { it.destinationDir })
            modules("java.naming", "jdk.accessibility", "jdk.crypto.ec")

            windows {
                iconFile = file("icons/meower.ico")
                // Installs for one person, so nobody needs an administrator.
                perUserInstall = true
                menu = true
                shortcut = true
                dirChooser = false
                // Stays the same forever: it is how an update finds what to replace.
                upgradeUuid = "6f5a4b0e-5f0c-4c0e-9d53-3b8f2f6f7c1d"
            }
            macOS {
                iconFile = file("icons/meower.icns")
                bundleID = "io.github.starglower.meowersip.desktop"
                minimumSystemVersion = "12.0"
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSMicrophoneUsageDescription</key>
                        <string>Meower needs the microphone for calls.</string>
                        <key>CFBundleURLTypes</key>
                        <array><dict>
                            <key>CFBundleURLName</key><string>Meower SIP</string>
                            <key>CFBundleURLSchemes</key>
                            <array><string>meower</string><string>tel</string><string>sip</string></array>
                        </dict></array>
                    """.trimIndent()
                }
            }
            linux {
                iconFile = file("icons/meower.png")
                packageName = "meower-sip"
                menuGroup = "Network;Telephony"
                appCategory = "comm"
                debMaintainer = "star-glower@users.noreply.github.com"
                shortcut = true
            }
        }
    }
}
