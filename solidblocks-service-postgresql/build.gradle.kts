plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.spring") version "2.1.21"
}

dependencies {
    implementation(project(":solidblocks-base"))
}

