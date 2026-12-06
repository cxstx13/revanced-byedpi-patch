plugins {
    kotlin("jvm")
}

group = "com.revanced.patches"
version = "1.0.0"

dependencies {
    compileOnly("app.revanced:revanced-patcher:21.1.0-dev.5")
    compileOnly("com.android.tools.smali:smali-dexlib2:3.0.8")
}

kotlin {
    jvmToolchain(17)
}
