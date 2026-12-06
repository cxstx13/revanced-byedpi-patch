plugins {
    kotlin("jvm")
}

group = "com.revanced.patches"
version = "1.0.0"

dependencies {
    compileOnly("com.revanced:revanced-patcher:22.0.1")
    compileOnly("com.android.tools.smali:smali-dexlib2:3.0.8")
}

kotlin {
    jvmToolchain(17)
}
