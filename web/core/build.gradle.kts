plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.serialization)
}

val generateBridge = tasks.register<Exec>("generateBridge") {
    inputs.files("generate.py", fileTree("../program") { include("**/*.json") }, rootProject.file("app/src/main/kotlin/tech/levian/body/ui/format/LoadEntry.kt"), rootProject.fileTree("core/data/src/main") { exclude("assets/media/*.webp") },
        rootProject.fileTree("core/data/schemas"), rootProject.fileTree("core/data/src/test/kotlin"),
        rootProject.fileTree("core/engine/src/test/kotlin"))
    outputs.dir(layout.buildDirectory.dir("bridge"))
    commandLine("python3", "generate.py")
}

kotlin {
    js {
        useCommonJs()
        nodejs()
        binaries.executable()
    }
    sourceSets {
        jsMain {
            kotlin.srcDir("../../core/data/src/main/kotlin")
            kotlin.exclude(listOf("AndroidGym", "GymDatabase", "GymBackup", "BackupArchive", "BackupCrypto",
                "BackupTables", "DayMigration", "PhotoImages", "StoredPhotos", "SplitType").map { "**/$it.kt" })
            kotlin.srcDirs("../../core/model/src/main/kotlin", "../../core/engine/src/main/kotlin",
                layout.buildDirectory.dir("bridge/main"))
            dependencies {
                implementation(libs.coroutines)
                implementation(libs.serialization.json)
            }
        }
        jsTest {
            kotlin.srcDir(layout.buildDirectory.dir("bridge/test"))
        }
    }
}
tasks.named("compileKotlinJs") { dependsOn(generateBridge) }

// Use the installed Node, with dependencies isolated from the app and server.
val packages = mapOf(
    "@js-joda/core" to libs.versions.joda.get(),
    "@js-joda/timezone" to libs.versions.timezone.get(),
    "sql.js" to libs.versions.sqljs.get(),
    "fflate" to libs.versions.fflate.get(),
    "esbuild" to libs.versions.esbuild.get(),
    "fake-indexeddb" to libs.versions.fakeIndexedDb.get(),
)
val work = layout.buildDirectory.get().asFile
val installWeb = tasks.register<Exec>("installWeb") {
    inputs.properties(packages)
    inputs.file("package-lock.json")
    outputs.dir(work.resolve("node_modules"))
    workingDir(work)
    doFirst {
        work.mkdirs()
        work.resolve("package.json").writeText(packages.entries.joinToString(",",
            """{"private":true,"dependencies":{""", "}}") { (name, version) -> """"$name":"$version"""" })
        file("package-lock.json").copyTo(work.resolve("package-lock.json"), overwrite = true)
    }
    commandLine("npm", "ci", "--cache", gradle.gradleUserHomeDir.resolve("caches/web-npm"),
        "--ignore-scripts", "--no-audit", "--no-fund")
}

val browserBundle = tasks.register<Exec>("browserBundle") {
    dependsOn(installWeb, "compileProductionExecutableKotlinJs")
    inputs.file(rootProject.file("core/data/src/main/assets/media/moves/manifest.json"))
    inputs.files("bundle.mjs", "package-lock.json", fileTree("src/browser"), work.resolve("compileSync/js/main/productionExecutable/kotlin"))
    outputs.files(work.resolve("dist/core.mjs"), work.resolve("dist/sql-wasm-browser.wasm"))
    commandLine("node", "bundle.mjs")
}
val webTest = tasks.register<Exec>("webTest") {
    group = "verification"
    description = "Run the shared Kotlin suites, JVM parity trace and bundled IndexedDB tests under Node."
    dependsOn(browserBundle, "compileTestDevelopmentExecutableKotlinJs", ":core:data:testDebugUnitTest")
    commandLine("node", "--test", "--test-reporter=spec", "test/shared.mjs", "test/browser.mjs", "test/model.mjs",
        "test/program-data.mjs", "test/program.mjs")
}
tasks.named("check") { dependsOn(webTest) }
