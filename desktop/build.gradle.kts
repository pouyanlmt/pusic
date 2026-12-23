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
dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    // Libraries from :shared
    implementation("io.ktor:ktor-client-core:3.5.2")
    implementation("io.ktor:ktor-client-okhttp:3.5.2")
    implementation("io.ktor:ktor-client-websockets:3.5.2")
    implementation("io.ktor:ktor-client-content-negotiation:3.5.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jsoup:jsoup:1.22.2")
    implementation("com.github.MetrolistGroup.innertubex:innertubex:v0.14.0")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")

    // Libraries from :sharedUi
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("dev.chrisbanes.haze:haze:1.3.1")
    implementation("dev.chrisbanes.haze:haze-materials:1.3.1")

    // Windows audio + local music tags
    implementation("uk.co.caprica:vlcj:4.8.3")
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
sourceSets {
    main {
        kotlin {
            // Borrow all 135 files from :shared and 79 cross-platform files from :sharedUi
            srcDir("../shared/src/main/kotlin")
            srcDir("../sharedUi/src/main/kotlin")

            // Skip the 9 Android-only files
            exclude("**/*.android.kt")
            exclude("com/music/bitchord/sharedui/resources/Res.kt")
            exclude("org/jetbrains/compose/resources/ComposeResourcesBridge.kt")
        }
        resources {
            // Let Windows read your existing strings, images, and fonts
            srcDir("../sharedUi/src/main/res")
        }
    }
}
