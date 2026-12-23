import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.music.bitchord"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  androidResources {
    ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~:!*.onnx"
  }

  defaultConfig {
    applicationId = "com.aistudio.bitchord.mpqzrk"
    minSdk = 26
    targetSdk = 36
    versionCode = 47
    versionName = "1.11.1"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    buildConfigField("String", "LASTFM_API_KEY", "\"\"")
    buildConfigField("String", "LASTFM_SECRET", "\"\"")
    buildConfigField("String", "LISTEN_TOGETHER_SERVER", "\"https://bitchord-listen-together.onrender.com\"")
    buildConfigField("String", "ADDON_AUTH_URL", "\"https://bitchord-auth.kushagrasingh.in\"")
    buildConfigField("String", "UPDATE_APK_PREFIX", "\"BitChord-\"")
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  packaging {
    resources {
      excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
      pickFirsts += setOf("META-INF/LICENSE.md", "META-INF/LICENSE.txt", "META-INF/NOTICE.md")
    }
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
    }
  }

  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

tasks.configureEach {
  if (name == "checkDebugAarMetadata" || name == "checkReleaseAarMetadata") {
    actions.clear()
    doLast {
      outputs.files.files.forEach { it.mkdirs() }
    }
  }
}

val newPipeExtractorRaw: Configuration by configurations.creating {
  isTransitive = false
  isCanBeConsumed = false
}

dependencies {
  newPipeExtractorRaw("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")
}

val newPipeExtractorStripped = tasks.register<org.gradle.api.tasks.bundling.Jar>("stripNewPipeExtractorUtils") {
  archiveFileName.set("NewPipeExtractor-v0.26.3-noutils.jar")
  destinationDirectory.set(layout.buildDirectory.dir("stripped-libs"))
  from(provider { newPipeExtractorRaw.map { zipTree(it) } }) {
    exclude("org/schabi/newpipe/extractor/utils/Utils.class")
    exclude("org/schabi/newpipe/extractor/utils/Utils\$*.class")
  }
}

dependencies {
  implementation(project(":shared"))
  implementation(project(":sharedUi"))

  val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
  implementation(composeBom)
  implementation("androidx.compose.foundation:foundation:1.10.0")
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.ui:ui-graphics")
  implementation("androidx.compose.ui:ui-tooling-preview")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-extended")
  implementation("androidx.activity:activity-compose:1.10.1")
  implementation("androidx.navigation:navigation-compose:2.8.9")
  implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
  implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
  implementation("androidx.lifecycle:lifecycle-process:2.8.7")
  implementation("androidx.work:work-runtime-ktx:2.10.1")
  implementation("androidx.core:core-ktx:1.15.0")
  implementation("androidx.appcompat:appcompat:1.7.0")
  implementation("androidx.webkit:webkit:1.14.0")
  debugImplementation("androidx.compose.ui:ui-tooling")

  // Media playback: Media3 / ExoPlayer
  implementation("androidx.media3:media3-exoplayer:1.11.1")
  implementation("androidx.media3:media3-session:1.11.1")
  implementation("androidx.media3:media3-common:1.11.1")
  implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
  implementation("androidx.media3:media3-transformer:1.11.1")
  implementation("androidx.media3:media3-effect:1.11.1")
  implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
  implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.9.0")

  // Images: Coil 3 + Palette
  implementation("io.coil-kt.coil3:coil-compose:3.0.4")
  implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
  implementation("io.coil-kt.coil3:coil-svg:3.0.4")
  implementation("com.github.cosmictaserdev-creator.Jetpack_SF_Symbols:sfsymbols-android:1.1.1") {
    isTransitive = false
  }
  implementation("androidx.palette:palette-ktx:1.0.0")

  // Frosted glass / progressive blur
  implementation("dev.chrisbanes.haze:haze:1.3.1")
  implementation("dev.chrisbanes.haze:haze-materials:1.3.1")

  // QR encoding
  implementation("com.google.zxing:core:3.5.3")

  // Firebase AI Logic & App Check
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.ai)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)

  // Markdown rendering
  implementation("com.halilibo.compose-richtext:richtext-ui-material3:0.20.0")
  implementation("com.halilibo.compose-richtext:richtext-commonmark:0.20.0")

  // Innertube (YouTube Music) client: Ktor + kotlinx.serialization
  implementation("io.ktor:ktor-client-core:3.5.2")
  implementation("io.ktor:ktor-client-okhttp:3.5.2")
  implementation("io.ktor:ktor-client-content-negotiation:3.5.2")
  implementation("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
  implementation("io.ktor:ktor-client-websockets:3.5.2")
  implementation("io.ktor:ktor-server-cio:3.5.2")
  implementation("io.ktor:ktor-server-websockets:3.5.2")

  // YouTube stream extraction
  implementation("com.github.MetrolistGroup.innertubex:innertubex-android:v0.14.0")
  implementation(files(newPipeExtractorStripped))
  implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")
  implementation("org.jsoup:jsoup:1.22.2")
  implementation("com.google.code.findbugs:jsr305:3.0.2")
  implementation("com.google.protobuf:protobuf-javalite:4.35.0")
  implementation("org.mozilla:rhino:1.8.1")
  implementation("org.mozilla:rhino-engine:1.8.1")

  // Auth/session storage
  implementation("androidx.security:security-crypto:1.1.0-alpha06")

  // JS module execution
  implementation("io.github.dokar3:quickjs-kt-android:1.0.14")

  // SMB file shares
  implementation("com.hierynomus:smbj:0.15.0")

  // Automix ONNX runtime
  implementation(files("libs/onnxruntime-android-1.28.0-automix.aar"))

  // Casting & Wear & Drive Auth
  implementation("com.google.android.gms:play-services-cast-framework:22.2.0")
  implementation("androidx.mediarouter:mediarouter:1.8.1")
  implementation("com.google.android.gms:play-services-wearable:20.0.1")
  implementation("com.google.android.gms:play-services-auth:21.3.0")
  // Watch installer dependencies removed
  // implementation("androidx.wear:wear-remote-interactions:1.1.0")
  // implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
  // implementation("org.conscrypt:conscrypt-android:2.5.3")
  // implementation("org.bouncycastle:bcpkix-jdk18on:1.85")

  // Tests
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
}
