plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.serialization)
    `java-library`
}

kotlin {
    jvmToolchain(21)
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}
java.targetCompatibility = JavaVersion.VERSION_17

dependencies {
    implementation(libs.serialization.json)
    api(libs.coroutines)
}
