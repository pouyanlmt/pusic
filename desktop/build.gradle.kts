import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    // Reuse your shared logic & UI
    implementation(project(":shared"))
    implementation(project(":sharedUi"))

    // Needed at runtime on desktop (compileOnly in :shared)
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")

    // Coroutines for Swing/Compose Desktop Main dispatcher
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")

    // Audio playback engine for Windows (supports Opus/WebM/M4A/FLAC/MP3)
    implementation("uk.co.caprica:vlcj:4.8.3")

    // Local audio metadata tagging (replaces Android MediaStore/MediaTagger)
    implementation("net.jthink:jaudiotagger:3.0.1")
}

compose.desktop {
    application {
        mainClass = "com.music.bitchord.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "Pusic"
            packageVersion = "1.11.1"
            description = "Pusic for Windows"

            windows {
                // Replace with your own fixed UUID (generate one once and keep it forever)
                upgradeUuid = "8f4b3e2a-9c71-4d62-b5a0-3c8e7f1d9a42"
                menuGroup = "Pusic"
                shortcut = true
                // Optional: convert your app icon to .ico and uncomment:
                // iconFile.set(project.file("src/main/resources/icon.ico"))
            }
        }
    }
}
