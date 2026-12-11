plugins {
    id("org.jetbrains.kotlin.jvm")
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"

kotlin {
    jvmToolchain(11)
}

dependencies {
    // api: gateway contributors return Core's HostContribution types through this SPI.
    api(libs.lokal.sdk.host.spi)
    compileOnly(gradleApi())
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
