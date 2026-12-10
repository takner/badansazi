plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

kotlin {
    jvmToolchain(21)
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}
java.targetCompatibility = JavaVersion.VERSION_17

dependencies {
    api(project(":core:model"))
    testImplementation(libs.junit)
}
