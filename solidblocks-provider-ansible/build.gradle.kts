plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    // api: LibvirtVm and TypedRole appear in AnsibleRoles' public constructor
    api(project(":solidblocks-provider-libvirt"))
    api(project(":solidblocks-ansible"))
    implementation(project(":solidblocks-cloud-api"))
    // api: SecretLookup appears in AnsibleHttpNotify's public constructor
    api(project(":solidblocks-core"))
    implementation("org.springframework:spring-context:6.2.11")

    testImplementation(testFixtures(project(":solidblocks-cloud-api")))
    testImplementation(testFixtures(project(":solidblocks-provider-libvirt")))
    testImplementation(testFixtures(project(":solidblocks-model")))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation("de.solidblocks:ssh:0.0.0")
    testImplementation("org.postgresql:postgresql:42.7.4")
}
