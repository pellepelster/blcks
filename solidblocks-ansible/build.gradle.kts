plugins {
    id("de.solidblocks.kotlin-conventions")
    kotlin("plugin.serialization") version "2.3.0"
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation(project(":solidblocks-utils"))
    api(project(":solidblocks-pki"))

    testImplementation(project(":solidblocks-provider-libvirt"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
    testImplementation("org.wiremock:wiremock-standalone:3.9.2")
    testImplementation("org.postgresql:postgresql:42.7.4")
    // pgjdbc needs client keys as PKCS#8 DER; used to convert the PEM keys from solidblocks-pki.
    testImplementation("org.bouncycastle:bcpkix-jdk18on:1.81")
    testImplementation("de.solidblocks:infra-test:0.0.0")
    // infra-test pulls the S3 client in at runtime only; tests that inspect
    // bucket contents themselves need it on the compile classpath.
    testImplementation("com.amazonaws:aws-java-sdk-s3:1.12.455")
    testImplementation("de.solidblocks:ssh:0.0.0")
}

tasks.processResources {
    from(layout.projectDirectory.dir("ansible_collections")) {
        into("ansible_collections")
        exclude("**/__pycache__/**")
    }
}
