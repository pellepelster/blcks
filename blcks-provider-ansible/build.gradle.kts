plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    // api: LibvirtVm and TypedRole appear in AnsibleRoles' public constructor
    api(project(":blcks-provider-libvirt"))
    api(project(":blcks-ansible"))
    implementation(project(":blcks-cloud-api"))
    // api: SecretLookup appears in AnsibleHttpNotify's public constructor
    api(project(":blcks-core"))
    implementation("org.springframework:spring-context:6.2.11")

    testImplementation(testFixtures(project(":blcks-cloud-api")))
    testImplementation(testFixtures(project(":blcks-provider-libvirt")))
    testImplementation(testFixtures(project(":blcks-model")))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation("de.solidblocks:ssh:0.0.0")
    testImplementation("org.postgresql:postgresql:42.7.4")
}
