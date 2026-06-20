plugins {
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.serialization") version "2.1.21"
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation(project(":solidblocks-utils"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    testImplementation("org.wiremock:wiremock-standalone:3.9.2")
    testImplementation("org.postgresql:postgresql:42.7.4")
}

tasks.test {
    // Drives the real `mise libvirt` CLI to create and destroy a VM on a
    // libvirt/KVM host, so it is opt-in: it only runs when LIBVIRT=1 is set (see
    // the `@EnabledIfEnvironmentVariable` on the test and the `mise libvirt:test`
    // task). Always re-run; the result depends on live host state.
    outputs.upToDateWhen { false }
}
