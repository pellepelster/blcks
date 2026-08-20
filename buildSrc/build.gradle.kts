plugins {
    `kotlin-dsl`
}

repositories {
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.0")
    // kotlin("plugin.spring") and kotlin("plugin.serialization"), version-less in the modules
    implementation("org.jetbrains.kotlin:kotlin-allopen:2.3.0")
    implementation("org.jetbrains.kotlin:kotlin-serialization:2.3.0")
    implementation("com.diffplug.spotless:spotless-plugin-gradle:7.0.2")
    implementation("com.github.node-gradle:gradle-node-plugin:7.1.0")
    implementation("org.openapitools:openapi-generator-gradle-plugin:7.14.0")
}
