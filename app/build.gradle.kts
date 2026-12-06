plugins {
    kotlin("jvm")
}

group = "com.revanced.patches"
version = "1.0.0"

patches {
    about {
        name = "ByeDPI YouTube Patch"
        description = "Integrates ByeDPI directly into YouTube without VpnService"
        author = "cxstx13"
        license = "GPL-3.0"
    }
}

dependencies {
    compileOnly("app.revanced:revanced-patcher:21.0.0")
    compileOnly("com.android.tools.smali:smali-dexlib2:3.0.8")
}

kotlin {
    jvmToolchain(17)
}
