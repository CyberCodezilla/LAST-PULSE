plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
}

fun propOrEmpty(name: String): String {
  val fromProp = project.findProperty(name)?.toString()?.trim().orEmpty()
  if (fromProp.isNotEmpty()) return fromProp
  return System.getenv(name)?.trim().orEmpty()
}

fun String.escapeBuildConfig(): String =
  replace("\\", "\\\\").replace("\"", "\\\"")

val cloudBaseUrl = propOrEmpty("LASTPULSE_CLOUD_BASE_URL").escapeBuildConfig()
val cognitoDomain = propOrEmpty("LASTPULSE_COGNITO_DOMAIN").escapeBuildConfig()
val cognitoClientId = propOrEmpty("LASTPULSE_COGNITO_CLIENT_ID").escapeBuildConfig()
val cognitoRedirectUri = propOrEmpty("LASTPULSE_COGNITO_REDIRECT_URI").ifEmpty {
  "lastpulse://auth/callback"
}.escapeBuildConfig()

val robolectricSdk14 by configurations.creating {
  isCanBeConsumed = false
  isCanBeResolved = true
}
val robolectricSdk15 by configurations.creating {
  isCanBeConsumed = false
  isCanBeResolved = true
}

val robolectricOfflineDepsDir = layout.buildDirectory.dir("robolectric-deps")
val syncRobolectricOfflineDeps by tasks.registering(Sync::class) {
  from(robolectricSdk14)
  from(robolectricSdk15)
  into(robolectricOfflineDepsDir)
}

android {
  namespace = "com.cybercodezilla.lastpulse"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.cybercodezilla.lastpulse"
    minSdk = 29
    targetSdk = 35
    versionCode = 1
    versionName = "1.2.0"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    manifestPlaceholders["authRedirectScheme"] = "lastpulse"
    manifestPlaceholders["authRedirectHost"] = "auth"

    buildConfigField("String", "CLOUD_BASE_URL", "\"$cloudBaseUrl\"")
    buildConfigField("String", "COGNITO_DOMAIN", "\"$cognitoDomain\"")
    buildConfigField("String", "COGNITO_CLIENT_ID", "\"$cognitoClientId\"")
    buildConfigField("String", "COGNITO_REDIRECT_URI", "\"$cognitoRedirectUri\"")
    buildConfigField("int", "PROTOCOL_VERSION", "1")
    buildConfigField("String", "CSI_POLICY_VERSION", "\"csi-v1\"")
    buildConfigField("String", "RANKING_POLICY_VERSION", "\"RANK_POLICY_2\"")
  }

  flavorDimensions += "environment"
  productFlavors {
    create("demo") {
      dimension = "environment"
      applicationIdSuffix = ".demo"
      versionNameSuffix = "-demo"
      buildConfigField("boolean", "IS_DEMO_BUILD", "true")
      resValue("string", "app_name", "LASTPULSE (Demo)")
    }
    create("production") {
      dimension = "environment"
      buildConfigField("boolean", "IS_DEMO_BUILD", "false")
      resValue("string", "app_name", "LASTPULSE")
    }
  }

  buildTypes {
    debug {
      isMinifyEnabled = false
    }
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"
      )
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    resValues = true
    shaders = false
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
      all {
        it.maxHeapSize = "768m"
        it.dependsOn(syncRobolectricOfflineDeps)
        it.systemProperty("robolectric.offline", "true")
        it.systemProperty(
          "robolectric.dependency.dir",
          robolectricOfflineDepsDir.get().asFile.absolutePath
        )
      }
    }
  }

  lint {
    abortOnError = true
    warningsAsErrors = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
  arg("room.incremental", "true")
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.browser)

  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  debugImplementation(libs.androidx.compose.ui.tooling)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)

  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.google.nearby.connections)
  implementation(libs.google.tink.android)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.androidx.room.testing)
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.robolectric)
  add("robolectricSdk14", libs.robolectric.android14)
  add("robolectricSdk15", libs.robolectric.android15)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.androidx.test.ext.junit)

  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
  androidTestImplementation(libs.androidx.room.testing)
  androidTestImplementation(libs.androidx.work.testing)
}
