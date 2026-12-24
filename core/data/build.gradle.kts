plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

room { schemaDirectory("$projectDir/schemas") }

android {
    namespace = "tech.levian.body.data"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    defaultConfig.minSdk = libs.versions.minSdk.get().toInt()
    sourceSets["test"].resources.srcDir("schemas")
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.exifinterface)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.serialization.json)
    implementation(project(":core:model"))
    implementation(project(":core:engine"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

tasks.withType<Test>().configureEach {
    systemProperty("maven.repo.local", gradle.gradleUserHomeDir.resolve("caches/robolectric").absolutePath)
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}
apply(from = "validate-catalog.gradle.kts")

val checkRoomMigrations = tasks.register("checkRoomMigrations") {
    val sources = fileTree("src/main") { include("**/*.kt", "**/*.java") }
    inputs.files(sources)
    doLast {
        val destructive = Regex("""\bfallbackToDestructiveMigration\w*\s*\(""")
        check(sources.none { destructive.containsMatchIn(it.readText()) }) {
            "Destructive Room migration is forbidden"
        }
    }
}
tasks.named("preBuild").configure { dependsOn(checkRoomMigrations) }

val checkFoodCatalog = tasks.register<Exec>("checkFoodCatalog") {
    inputs.files("src/main/assets/foods.json", rootProject.fileTree("tools/food"))
    commandLine("python3", rootProject.file("tools/food/check.py"))
}
tasks.named("preBuild").configure { dependsOn(checkFoodCatalog) }

tasks.withType<Test>().configureEach {
    val parity = layout.buildDirectory.dir("parity/$name")
    systemProperty("parityOutput", parity.get().asFile.absolutePath)
    outputs.dir(parity)
}
