plugins {
    kotlin("jvm")
    id("app.revanced.patches")
}

group = "com.revanced.patches"
version = "1.0.0"

repositories {
    google()
    mavenCentral()
}

kotlin {
    jvmToolchain(17)
}
