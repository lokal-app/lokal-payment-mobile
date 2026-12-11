plugins {
    id("org.jetbrains.kotlin.jvm")
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"

kotlin {
    jvmToolchain(11)
}

dependencies {
    api(libs.lokal.sdk.host.android.spi)
    compileOnly(gradleApi())
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
