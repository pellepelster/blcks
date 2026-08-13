plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    implementation("org.bouncycastle:bcpkix-jdk18on:1.81")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
}
