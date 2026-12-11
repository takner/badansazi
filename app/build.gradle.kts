import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "tech.levian.body"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    defaultConfig {
        applicationId = "tech.levian.body"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 2
        versionName = "0.2"
    }
    val signingPath = providers.environmentVariable("BADANSAZI_KEYSTORE_PROPERTIES").orNull
    if (signingPath != null && file(signingPath).isFile) {
        fun externalFile(input: File): File = input.canonicalFile.also {
            require(it.isFile && !it.toPath().startsWith(rootDir.canonicalFile.toPath())) {
                "Release signing files must exist outside the repository"
            }
        }
        val signingFile = externalFile(file(signingPath))
        val keys = Properties().apply { signingFile.inputStream().use { load(it) } }
        val store = externalFile(signingFile.parentFile.resolve(keys.getProperty("storeFile")))
        signingConfigs.create("external") {
            storeFile = store
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("keyPassword")
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("external")
    }
    sourceSets["main"].res.srcDir("src/main/platform/res")
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.serialization.json)
    implementation(project(":core:model"))
    implementation(project(":core:engine"))
    implementation(project(":core:data"))
    debugImplementation(project(":core:testing"))
    implementation(platform(libs.compose.bom))
    implementation(libs.activity)
    implementation(libs.compose.material)
    implementation(libs.navigation)
    testImplementation(libs.compose.test)
    testImplementation(libs.compose.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
}

tasks.withType<Test>().configureEach {
    systemProperty("maven.repo.local", gradle.gradleUserHomeDir.resolve("caches/robolectric").absolutePath)
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}

apply(from = "check-network.gradle.kts")
