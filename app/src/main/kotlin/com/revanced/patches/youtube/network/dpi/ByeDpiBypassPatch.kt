package com.revanced.patches.youtube.network.dpi

import app.revanced.patcher.extensions.InstructionExtensions.addInstruction
import app.revanced.patcher.extensions.InstructionExtensions.replaceInstruction
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.Option
import app.revanced.patcher.patch.Patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File

private const val EXTENSION_CLASS = "Lcom/revanced/patches/youtube/network/dpi/ByeDpiNative;"

@Suppress("unused")
val byeDpiBypassPatch: Patch<BytecodePatchContext> = object : Patch<BytecodePatchContext> {
    override val name = "ByeDPI bypass"
    override val description = "Integrates ByeDPI engine directly into YouTube process to bypass DPI without VpnService."
    override val use = true
    override val dependencies = emptySet<Patch<*>>()
    override val compatiblePackages = mapOf(
        "com.google.android.youtube" to setOf("19.47.53", "20.05.46", "20.51.39")
    )
    override val options = emptyMap<String, Option<*>>()
    override val extensionInputStream = object {}.javaClass.getResourceAsStream("/extensions/extension.rve")

    override fun execute(context: BytecodePatchContext) {
        var appHooked = false
        var quicPatchedCount = 0

        context.classes.forEach { classDef ->
            if (!appHooked && classDef.type.endsWith("YouTubeApplication;")) {
                val mutableClass = context.proxy(classDef).mutableClass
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

            classDef.methods.forEach { method ->
                val impl = method.implementation ?: return@forEach
                var prevInst: Instruction? = null
                impl.instructions.forEachIndexed { index, instruction ->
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
                                val mutableMethod = context.proxy(classDef).mutableClass.methods.first {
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

        if (!appHooked) {
            throw Exception("Failed to find YouTubeApplication.onCreate()")
        }

        val stream = object {}.javaClass.getResourceAsStream("/lib/arm64-v8a/libbyedpi_hook.so")
            ?: throw Exception("Embedded libbyedpi_hook.so not found inside patch bundle!")
        val apkRoot = File(System.getProperty("java.io.tmpdir") ?: ".").walkTopDown()
            .firstOrNull { it.isDirectory && File(it, "AndroidManifest.xml").exists() }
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
