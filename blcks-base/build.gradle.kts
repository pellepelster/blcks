plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    api(platform("org.springframework.boot:spring-boot-dependencies:3.5.6"))
    api("org.springframework.boot:spring-boot")
    implementation("org.springframework.security:spring-security-crypto")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
}
