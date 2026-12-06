package com.revanced.patches.youtube.network.dpi

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.revanced.patcher.extensions.InstructionExtensions.addInstruction
import com.revanced.patcher.extensions.InstructionExtensions.replaceInstruction
import com.revanced.patcher.patch.bytecodePatch
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

private const val EXTENSION_CLASS = "Lcom/revanced/patches/youtube/network/dpi/ByeDpiNative;"

@Suppress("unused")
val byeDpiBypassPatch = bytecodePatch(
    name = "ByeDPI bypass",
    description = "Integrates ByeDPI engine directly into YouTube process to bypass DPI without VpnService."
) {
    compatibleWith(
        "com.google.android.youtube"(
            "19.47.53",
            "20.05.46",
            "20.40.45",
            "20.51.39"
        )
    )

    extendWith("extensions/extension.rve")

    apply {
        var appHooked = false
        var quicPatchedCount = 0

        val classesSnapshot = classDefs.toList()
        val classMap = classesSnapshot.associateBy { it.type }

        // 1. Определяем реальное (возможно обфусцированное) имя класса Application из AndroidManifest.xml
        val apkRoot = File(System.getProperty("java.io.tmpdir") ?: ".").walkTopDown()
            .firstOrNull { it.isDirectory && File(it, "AndroidManifest.xml").exists() }

        var appClassDescriptor: String? = null
        if (apkRoot != null) {
            try {
                val manifestFile = File(apkRoot, "AndroidManifest.xml")
                val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifestFile)
                val appNodes = doc.getElementsByTagName("application")
                if (appNodes.length > 0) {
                    val appName = appNodes.item(0).attributes?.getNamedItem("android:name")?.nodeValue
                    if (!appName.isNullOrBlank()) {
                        appClassDescriptor = "L" + appName.replace('.', '/') + ";"
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 2. Ищем onCreate() в самом классе Application или его суперклассах
        var currentType = appClassDescriptor
        while (currentType != null && currentType != "Landroid/app/Application;" && currentType != "Ljava/lang/Object;") {
            val classDef = classMap[currentType] ?: break
            val hasOnCreate = classDef.methods.any { it.name == "onCreate" && it.parameters.isEmpty() }
            if (hasOnCreate) {
                val mutableClass = proxy(classDef).mutableClass
                val onCreate = mutableClass.methods.first {
                    it.name == "onCreate" && it.parameters.isEmpty()
                }
                onCreate.addInstruction(
                    0,
                    "invoke-static {}, $EXTENSION_CLASS->start()V"
                )
                appHooked = true
                println("ByeDPI Patch: Hooked onCreate() in $currentType")
                break
            }
            currentType = classDef.superclass
        }

        // Резервный поиск, если манифест не прочитался: ищем любой класс YouTube с onCreate(), наследующий Application
        if (!appHooked) {
            for (classDef in classesSnapshot) {
                if (classDef.type.startsWith("Lcom/google/android/apps/youtube/") &&
                    classDef.superclass != "Ljava/lang/Object;"
                ) {
                    val hasOnCreate = classDef.methods.any { it.name == "onCreate" && it.parameters.isEmpty() }
                    // Проверяем, ведет ли цепочка наследования к Application
                    var parent = classDef.superclass
                    var isApp = false
                    while (parent != null && parent != "Ljava/lang/Object;") {
                        if (parent == "Landroid/app/Application;" || parent == "Landroid/support/multidex/MultiDexApplication;") {
                            isApp = true
                            break
                        }
                        parent = classMap[parent]?.superclass
                    }
                    if (isApp && hasOnCreate) {
                        val mutableClass = proxy(classDef).mutableClass
                        val onCreate = mutableClass.methods.first {
                            it.name == "onCreate" && it.parameters.isEmpty()
                        }
                        onCreate.addInstruction(
                            0,
                            "invoke-static {}, $EXTENSION_CLASS->start()V"
                        )
                        appHooked = true
                        println("ByeDPI Patch: Fallback hooked onCreate() in ${classDef.type}")
                        break
                    }
                }
            }
        }

        if (!appHooked) {
            throw Exception("Failed to find Application.onCreate() (manifest class: $appClassDescriptor)")
        }

        // 3. Отключаем QUIC
        classesSnapshot.forEach { classDef ->
            classDef.methods.toList().forEach { method ->
                val impl = method.implementation ?: return@forEach
                var prevInst: Instruction? = null
                impl.instructions.toList().forEachIndexed { index, instruction ->
                    if (instruction.opcode == Opcode.INVOKE_VIRTUAL ||
                        instruction.opcode == Opcode.INVOKE_INTERFACE
                    ) {
                        val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                        val prev = prevInst
                        if (ref != null &&
                            ref.name == "enableQuic" &&
                            ref.parameterTypes == listOf("Z") &&
                            prev != null &&
                            prev.opcode == Opcode.CONST_4
                        ) {
                            val invokeReg = (instruction as FiveRegisterInstruction).registerD
                            if ((prev as OneRegisterInstruction).registerA == invokeReg) {
                                val mutableMethod = proxy(classDef).mutableClass.methods.first {
                                    it.name == method.name &&
                                    it.parameterTypes == method.parameterTypes &&
                                    it.returnType == method.returnType
                                }
                                mutableMethod.replaceInstruction(
                                    index - 1,
                                    "const/4 v$invokeReg, 0x0"
                                )
                                quicPatchedCount++
                            }
                        }
                    }
                    prevInst = instruction
                }
            }
        }

        // 4. Копируем нативную библиотеку
        val stream = object {}.javaClass.getResourceAsStream("/lib/arm64-v8a/libbyedpi_hook.so")
            ?: throw Exception("Embedded libbyedpi_hook.so not found inside patch bundle!")
        if (apkRoot != null) {
            val targetDir = File(apkRoot, "lib/arm64-v8a")
            targetDir.mkdirs()
            File(targetDir, "libbyedpi_hook.so").outputStream().use { out ->
                stream.copyTo(out)
            }
        }

        println("ByeDPI Patch applied: QUIC disabled in $quicPatchedCount locations.")
    }
}
