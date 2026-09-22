plugins {
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.serialization")
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation(project(":blcks-utils"))
    implementation(project(":blcks-ssh"))
    api(project(":blcks-base"))
    api(project(":blcks-pki"))

    testImplementation(project(":blcks-provisioner-libvirt"))
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    testImplementation("org.wiremock:wiremock-standalone:3.9.2")
    testImplementation("org.postgresql:postgresql:42.7.4")
    testImplementation("org.bouncycastle:bcpkix-jdk18on:1.81")
    testImplementation(project(":blcks-infra-test"))
    testImplementation(project(":blcks-syft"))
    testImplementation("com.amazonaws:aws-java-sdk-s3:1.12.455")
}

tasks.test {
    maxParallelForks = 3
}

tasks.processResources {
    from(layout.projectDirectory.dir("ansible_collections")) {
        into("ansible_collections")
        exclude("**/__pycache__/**")
    }
}
