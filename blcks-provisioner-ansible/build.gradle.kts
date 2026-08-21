plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    // api: LibvirtVm and TypedRole appear in AnsibleRoles' public constructor
    api(project(":blcks-provisioner-libvirt"))
    api(project(":blcks-ansible"))
    implementation(project(":blcks-api"))
    // api: SecretLookup appears in AnsibleHttpNotify's public constructor
    api(project(":blcks-core"))
    implementation("org.springframework:spring-context:6.2.11")

    testImplementation(testFixtures(project(":blcks-api")))
    testImplementation(testFixtures(project(":blcks-provisioner-libvirt")))
    testImplementation(testFixtures(project(":blcks-model")))

    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation(project(":blcks-ssh"))
    testImplementation("org.postgresql:postgresql:42.7.4")
}
