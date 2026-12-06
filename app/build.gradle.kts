plugins {
    kotlin("jvm") version "2.3.10"
}

group = "com.revanced.patches"
version = "1.0.0"

dependencies {
    compileOnly("app.morphe:morphe-patcher:1.+")
    compileOnly("com.android.tools.smali:smali-dexlib2:3.0.8")
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.add("-Xskip-prerelease-check")
    }
}
