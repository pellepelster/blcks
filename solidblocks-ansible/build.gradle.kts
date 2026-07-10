plugins {
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.serialization") version "2.3.0"
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation(project(":solidblocks-utils"))

    testImplementation(project(":solidblocks-provider-libvirt"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    testImplementation("org.wiremock:wiremock-standalone:3.9.2")
    testImplementation("org.postgresql:postgresql:42.7.4")
    testImplementation("de.solidblocks:infra-test:0.0.0")
    testImplementation("de.solidblocks:ssh:0.0.0")
}

tasks.processResources {
    from(layout.projectDirectory.dir("ansible_collections")) {
        into("ansible_collections")
        exclude("**/__pycache__/**")
    }
}
