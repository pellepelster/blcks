plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.serialization")
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}
