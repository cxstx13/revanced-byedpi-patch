package com.revanced.patches.youtube.network.dpi

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION_CLASS = "Lcom/revanced/patches/youtube/network/dpi/ByeDpiNative;"

private val YOUTUBE_ORIG_COMPAT = Compatibility(
    name = "YouTube",
    packageName = "com.google.android.youtube"
)

private val YOUTUBE_MORPHE_COMPAT = Compatibility(
    name = "YouTube Morphe",
    packageName = "app.morphe.android.youtube"
)

val byeDpiNativeLibPatch = resourcePatch(
    name = "ByeDPI native library",
    description = "Embeds libbyedpi_hook.so into YouTube APK."
) {
    compatibleWith(YOUTUBE_ORIG_COMPAT, YOUTUBE_MORPHE_COMPAT)

    execute {
        val stream = object {}.javaClass.getResourceAsStream("/lib/arm64-v8a/libbyedpi_hook.so")
            ?: throw Exception("Embedded libbyedpi_hook.so not found inside patch bundle!")

        val targetFile = get("lib/arm64-v8a/libbyedpi_hook.so")
        targetFile.parentFile?.mkdirs()
        targetFile.outputStream().use { out ->
            stream.copyTo(out)
        }
    }
}

@Suppress("unused")
val byeDpiBypassPatch = bytecodePatch(
    name = "ByeDPI bypass",
    description = "Integrates ByeDPI engine directly into YouTube process to bypass DPI without VpnService."
) {
    dependsOn(byeDpiNativeLibPatch)

    compatibleWith(YOUTUBE_ORIG_COMPAT, YOUTUBE_MORPHE_COMPAT)

    extendWith("extensions/extension.mpe")

    execute {
        var appHooked = false
        var quicPatchedCount = 0

        val classesSnapshot = mutableListOf<ClassDef>()
        classDefForEach { classDef ->
            classesSnapshot.add(classDef)
        }
        val classMap = classesSnapshot.associateBy { it.type }

        val appSubclasses = classesSnapshot.filter { classDef ->
            var parent = classDef.superclass
            var depth = 0
            var isApp = false
            while (parent != null && parent != "Ljava/lang/Object;" && depth < 15) {
                if (parent == "Landroid/app/Application;" ||
                    parent == "Landroid/support/multidex/MultiDexApplication;" ||
                    parent == "Landroidx/multidex/MultiDexApplication;"
                ) {
                    isApp = true
                    break
                }
                parent = classMap[parent]?.superclass
                depth++
            }
            isApp
        }

        val allSuperclasses = classesSnapshot.mapNotNull { it.superclass }.toSet()
        val leafApps = appSubclasses.filter { it.type !in allSuperclasses }
        val targetCandidates = (leafApps + appSubclasses).distinct()

        for (candidate in targetCandidates) {
            var currentType: String? = candidate.type
            while (currentType != null &&
                currentType != "Landroid/app/Application;" &&
                currentType != "Ljava/lang/Object;"
            ) {
                val cls = classMap[currentType] ?: break
                val hasOnCreate = cls.methods.any { it.name == "onCreate" && it.parameters.isEmpty() }
                if (hasOnCreate) {
                    val mutableClass = mutableClassDefBy(cls)
                    val onCreate = mutableClass.methods.first {
                        it.name == "onCreate" && it.parameters.isEmpty()
                    }
                    onCreate.addInstruction(
                        0,
                        "invoke-static {}, $EXTENSION_CLASS->start()V"
                    )
                    appHooked = true
                    break
                }
                currentType = cls.superclass
            }
            if (appHooked) break
        }

        if (!appHooked) {
            throw Exception("Failed to find Application.onCreate()")
        }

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
                                val mutableMethod = mutableClassDefBy(classDef).methods.first {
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

        println("ByeDPI Patch applied: QUIC disabled in $quicPatchedCount locations.")
    }
}
