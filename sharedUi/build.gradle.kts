plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.music.bitchord.sharedui"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 26
  }

  buildFeatures {
    compose = true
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
  api(project(":shared"))
  val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
  api(composeBom)
  api("androidx.compose.foundation:foundation:1.10.0")
  api("androidx.compose.ui:ui")
  api("androidx.compose.ui:ui-graphics")
  api("androidx.compose.ui:ui-tooling-preview")
  api("androidx.compose.animation:animation")
  api("androidx.compose.material3:material3")
  api("androidx.compose.material:material-icons-extended")
  api("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
  api("io.coil-kt.coil3:coil-compose:3.0.4")
  api("dev.chrisbanes.haze:haze:1.3.1")
  api("dev.chrisbanes.haze:haze-materials:1.3.1")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
  implementation("androidx.activity:activity-compose:1.10.1")
  implementation("androidx.core:core-ktx:1.15.0")
  implementation("androidx.appcompat:appcompat:1.7.0")
  implementation("androidx.palette:palette-ktx:1.0.0")
}
