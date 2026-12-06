plugins {
    kotlin("jvm")
    id("app.revanced.patcher")
}

group = "com.revanced.patches"
version = "1.0.0"

repositories {
    google()
    mavenCentral()
}

dependencies {
    compileOnly("app.revanced:revanced-patcher:21.0.0")
    compileOnly("com.android.tools.smali:smali-dexlib2:3.0.8")
}

kotlin {
    jvmToolchain(17)
}
