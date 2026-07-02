plugins {
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    implementation(project(":solidblocks-cloud-api"))
    implementation("de.solidblocks:ssh:0.0.0")
    implementation("org.springframework:spring-context:6.2.11")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
}
