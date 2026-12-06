package com.revanced.patches.youtube.network.dpi

import app.revanced.patcher.extensions.InstructionExtensions.addInstruction
import app.revanced.patcher.extensions.InstructionExtensions.getInstruction
import app.revanced.patcher.extensions.InstructionExtensions.replaceInstruction
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patcher.patch.rawResourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File

private const val EXTENSION_CLASS = "Lcom/revanced/patches/youtube/network/dpi/ByeDpiNative;"

val byeDpiNativeLibPatch = rawResourcePatch(
    description = "Copies native libbyedpi_hook.so into YouTube APK."
) {
    execute {
        val soFile = File("native/build/arm64-v8a/libbyedpi_hook.so")
        if (soFile.exists()) {
            val targetDir = get("lib/arm64-v8a")
            targetDir.mkdirs()
            soFile.copyTo(File(targetDir, "libbyedpi_hook.so"), overwrite = true)
        } else {
            println("WARNING: libbyedpi_hook.so not found at ${soFile.absolutePath}")
        }
    }
}

@Suppress("unused")
val byeDpiBypassPatch = bytecodePatch(
    name = "ByeDPI bypass",
    description = "Integrates ByeDPI engine directly into YouTube process to bypass DPI without VpnService."
) {
    dependsOn(byeDpiNativeLibPatch)

    compatibleWith(
        "com.google.android.youtube"(
            "19.47.53",
            "20.05.46",
            "20.51.39"
        )
    )

    extendWith("extensions/extension.rve")

    execute {
        var appHooked = false
        var quicPatchedCount = 0

        classes.forEach { classDef ->
            // 1. Внедряем старт ByeDPI в YouTubeApplication.onCreate()
            if (!appHooked && classDef.type.endsWith("YouTubeApplication;")) {
                val mutableClass = proxy(classDef).mutableClass
                val onCreate = mutableClass.methods.find {
                    it.name == "onCreate" && it.parameters.isEmpty()
                }
                if (onCreate != null) {
                    onCreate.addInstruction(
                        0,
                        "invoke-static {}, $EXTENSION_CLASS->start()V"
                    )
                    appHooked = true
                }
            }

            // 2. Ищем вызовы enableQuic(true) в Cronet и меняем на enableQuic(false)
            classDef.methods.forEach { method ->
                val impl = method.implementation ?: return@forEach
                impl.instructions.forEachIndexed { index, instruction ->
                    if (instruction.opcode == Opcode.INVOKE_VIRTUAL ||
                        instruction.opcode == Opcode.INVOKE_INTERFACE
                    ) {
                        val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                        if (ref != null &&
                            ref.name == "enableQuic" &&
                            ref.parameterTypes == listOf("Z") &&
                            index > 0
                        ) {
                            val invokeReg = (instruction as FiveRegisterInstruction).registerD
                            val prevInst = impl.instructions[index - 1]
                            if (prevInst.opcode == Opcode.CONST_4 &&
                                (prevInst as OneRegisterInstruction).registerA == invokeReg
                            ) {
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
                }
            }
        }

        if (!appHooked) {
            throw Exception("Failed to find YouTubeApplication.onCreate()")
        }
        println("ByeDPI Patch applied: QUIC disabled in $quicPatchedCount locations.")
    }
}
