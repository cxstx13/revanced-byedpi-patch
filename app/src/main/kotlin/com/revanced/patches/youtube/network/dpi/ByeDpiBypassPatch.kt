package com.revanced.patches.youtube.network.dpi

import app.revanced.patcher.data.BytecodeContext
import app.revanced.patcher.extensions.InstructionExtensions.addInstruction
import app.revanced.patcher.extensions.InstructionExtensions.addInstructions
import app.revanced.patcher.extensions.InstructionExtensions.getInstruction
import app.revanced.patcher.extensions.InstructionExtensions.replaceInstruction
import app.revanced.patcher.patch.BytecodePatch
import app.revanced.patcher.patch.annotation.CompatiblePackage
import app.revanced.patcher.patch.annotation.Patch
import app.revanced.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c

@Patch(
    name = "ByeDPI bypass",
    description = "Integrates ByeDPI engine directly into YouTube process to bypass DPI without VpnService.",
    dependencies = [],
    compatiblePackages = [
        CompatiblePackage(
            name = "com.google.android.youtube",
            versions = ["19.05.36", "19.16.39", "19.43.41", "19.44.39", "19.47.53", "20.05.46"]
        )
    ]
)
@Suppress("unused")
object ByeDpiBypassPatch : BytecodePatch(
    setOf(
        // Здесь указываем классы, которые будем модифицировать
        "com.google.android.apps.youtube.app.YouTubeApplication",
        "com.google.android.libraries.youtube.net.cronet.CronetEngineBuilder"
    )
) {
    override fun execute(context: BytecodeContext) {
        // === ЧАСТЬ 1: Внедряем System.loadLibrary("byedpi_hook") в Application.onCreate ===
        val appClass = context.findClass("com.google.android.apps.youtube.app.YouTubeApplication")
            ?: throw PatchException("YouTubeApplication class not found")
        
        val appProxy = appClass.mutableClass
        val onCreateMethod = appProxy.methods.find { method ->
            method.name == "onCreate" && method.parameters.isEmpty()
        } ?: throw PatchException("onCreate method not found in YouTubeApplication")

        // Внедряем вызов System.loadLibrary("byedpi_hook") в начало onCreate
        // Smali: invoke-static {v0}, Ljava/lang/System;->loadLibrary(Ljava/lang/String;)V
        // Где v0 = регистр со строкой "byedpi_hook"
        
        // Сначала добавляем строку "byedpi_hook" в константный пул метода
        // Затем вызываем System.loadLibrary
        
        // Упрощённый подход: добавляем инструкции в начало метода
        val loadLibraryInstructions = """
            const-string v0, "byedpi_hook"
            invoke-static {v0}, Ljava/lang/System;->loadLibrary(Ljava/lang/String;)V
        """.trimIndent()
        
        onCreateMethod.addInstructions(0, loadLibraryInstructions)

        // === ЧАСТЬ 2: Вызываем инициализацию ByeDPI ===
        // После System.loadLibrary вызываем наш JNI-метод initByeDPI и initHooks
        val initInstructions = """
            invoke-static {}, Lcom/revanced/patches/youtube/network/dpi/ByeDpiNative;->initByeDPI()V
            invoke-static {}, Lcom/revanced/patches/youtube/network/dpi/ByeDpiNative;->initHooks()V
        """.trimIndent()
        
        // Добавляем после loadLibrary (смещение +2 инструкции)
        onCreateMethod.addInstructions(2, initInstructions)

        // === ЧАСТЬ 3: Отключаем QUIC в CronetEngine.Builder ===
        val cronetClass = context.findClass("com.google.android.libraries.youtube.net.cronet.CronetEngineBuilder")
            ?: throw PatchException("CronetEngineBuilder class not found")
        
        val cronetProxy = cronetClass.mutableClass
        
        // Находим метод, который создаёт CronetEngine.Builder и вызывает enableQuic
        // Обычно это метод build() или createEngine()
        val buildMethod = cronetProxy.methods.find { method ->
            method.name == "build" || method.name == "createEngine" || method.name == "getCronetEngine"
        }
        
        if (buildMethod != null) {
            // Внедряем вызов enableQuic(false) перед return
            // Smali: invoke-virtual {v0}, Lorg/chromium/net/CronetEngine$Builder;->enableQuic(Z)Lorg/chromium/net/CronetEngine$Builder;
            // Где v0 = экземпляр CronetEngine.Builder, v1 = false (0)
            
            val disableQuicInstructions = """
                const/4 v1, 0x0
                invoke-virtual {v0, v1}, Lorg/chromium/net/CronetEngine\$Builder;->enableQuic(Z)Lorg/chromium/net/CronetEngine\$Builder;
                move-result-object v0
            """.trimIndent()
            
            // Находим индекс return-инструкции и вставляем перед ней
            val returnIndex = buildMethod.instructions.indexOfLast { 
                it.opcode == Opcode.RETURN_OBJECT || it.opcode == Opcode.RETURN 
            }
            
            if (returnIndex >= 0) {
                buildMethod.addInstructions(returnIndex, disableQuicInstructions)
            } else {
                // Если return не найден, добавляем в конец
                buildMethod.addInstructions(disableQuicInstructions)
            }
        } else {
            throw PatchException("Build method not found in CronetEngineBuilder")
        }
    }
}

class PatchException(message: String) : Exception(message)