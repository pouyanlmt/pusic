plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.music.bitchord.shared"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 26
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

tasks.configureEach {
  if (name == "checkDebugAarMetadata" || name == "checkReleaseAarMetadata") {
    actions.clear()
    doLast {
      outputs.files.files.forEach { it.mkdirs() }
    }
  }
}

dependencies {
  compileOnly("com.microsoft.onnxruntime:onnxruntime:1.20.0")
  api("io.ktor:ktor-client-core:3.5.2")
  api("io.ktor:ktor-client-okhttp:3.5.2")
  api("io.ktor:ktor-client-websockets:3.5.2")
  api("io.ktor:ktor-client-content-negotiation:3.5.2")
  api("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
  api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
  api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
  api("org.jsoup:jsoup:1.22.2")
  api("com.github.MetrolistGroup.innertubex:innertubex:v0.14.0")
  compileOnly("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")
}
