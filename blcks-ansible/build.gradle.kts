plugins {
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.serialization")
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation(project(":blcks-utils"))
    // the run pins the machine's ssh host identity, which is rendered here
    implementation(project(":blcks-ssh"))
    // roles take typed resource ids, never their raw text (see doc/architecture/CODE.md)
    api(project(":blcks-base"))
    api(project(":blcks-pki"))

    testImplementation(project(":blcks-provisioner-libvirt"))
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    testImplementation("org.wiremock:wiremock-standalone:3.9.2")
    testImplementation("org.postgresql:postgresql:42.7.4")
    // pgjdbc needs client keys as PKCS#8 DER; used to convert the PEM keys from blcks-pki.
    testImplementation("org.bouncycastle:bcpkix-jdk18on:1.81")
    testImplementation(project(":blcks-infra-test"))
    // the sbom documents a machine reports are parsed to check it reported real ones
    testImplementation(project(":blcks-syft"))
    // infra-test pulls the S3 client in at runtime only; tests that inspect
    // bucket contents themselves need it on the compile classpath.
    testImplementation("com.amazonaws:aws-java-sdk-s3:1.12.455")
}

// the integration tests spend their time waiting on qemu vms, one vm per test;
// separate jvm forks run the test classes concurrently
tasks.test {
    maxParallelForks = 5
}

tasks.processResources {
    from(layout.projectDirectory.dir("ansible_collections")) {
        into("ansible_collections")
        exclude("**/__pycache__/**")
    }
}
