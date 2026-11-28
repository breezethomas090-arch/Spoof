import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.time.LocalDateTime
import java.time.ZoneOffset

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")

    // Images
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")

    // Second YouTube/SoundCloud/Bandcamp extractor (pure Java), same as the Android app
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")

    // QR codes (make + read)
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.zxing:javase:3.5.3")

    implementation("org.json:json:20240303")
}

// Version from build time, so each Windows installer upgrades the previous one
val stampVersion: String = run {
    val now = LocalDateTime.now(ZoneOffset.UTC)
    // MSI/EXE versions must be MAJOR.MINOR.BUILD with each part <= 255/255/65535
    "${now.year - 2021}.${now.monthValue}.${(now.dayOfMonth - 1) * 1440 + now.hour * 60 + now.minute}"
}

compose.desktop {
    application {
        mainClass = "audify.MainKt"
        jvmArgs += listOf("-Xmx768m", "-Dfile.encoding=UTF-8")

        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "Audify"
            packageVersion = stampVersion
            description = "Audify music player"
            vendor = "Audify"
            includeAllModules = true
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

            windows {
                iconFile.set(project.file("icons/audify.ico"))
                menuGroup = "Audify"
                shortcut = true
                menu = true
                dirChooser = true
                perUserInstall = true
                // Fixed id so new versions replace the old one
                upgradeUuid = "6f1d2b9e-6a43-4c1e-9d8a-3f6a0c5e7b21"
            }
        }
    }
}
