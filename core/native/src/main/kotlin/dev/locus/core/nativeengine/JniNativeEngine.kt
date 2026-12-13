package dev.locus.core.nativeengine

import dev.locus.core.agent.tools.apk.NativeArch
import dev.locus.core.agent.tools.apk.NativeEngine
import dev.locus.core.agent.tools.apk.NativeInsn
import dev.locus.core.agent.tools.apk.NativeMode

/**
 * Capstone disassembly and Keystone assembly over JNI (liblocusnative.so, built by CMake from
 * the pinned sources tools/fetch-native-sources.sh downloads; see NOTICE). Passed into the APK
 * tools from ToolCatalog, because core/agent is a plain JVM module and cannot load it.
 *
 * The native methods are bound by name, so R8 keeps this class and their names
 * (consumer-rules.pro, app/r8-kept-names.txt). Arch/mode cross as ordinals; the C++ side maps
 * them to CS_ARCH/KS_ARCH and CS_MODE/KS_MODE.
 */
object JniNativeEngine : NativeEngine {
    init {
        System.loadLibrary("locusnative")
    }

    override fun disassemble(
        arch: NativeArch,
        mode: NativeMode,
        bytes: ByteArray,
        address: Long,
        count: Int,
    ): List<NativeInsn> {
        require(bytes.isNotEmpty()) { "no code to disassemble" }
        require(count > 0) { "count must be positive" }
        return nativeDisassemble(arch.ordinal, mode.ordinal, bytes, address, count).map { line ->
            val parts = line.split('\t')
            require(parts.size == 5) { "malformed instruction from the native engine: $line" }
            NativeInsn(
                address = parts[0].toLong(),
                size = parts[1].toInt(),
                mnemonic = parts[2],
                operands = parts[3],
                bytes = parts[4].chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
            )
        }
    }

    override fun assemble(arch: NativeArch, mode: NativeMode, assembly: String, address: Long): ByteArray {
        require(assembly.isNotBlank()) { "no assembly given" }
        return nativeAssemble(arch.ordinal, mode.ordinal, assembly, address)
    }

    private external fun nativeDisassemble(
        arch: Int,
        mode: Int,
        code: ByteArray,
        address: Long,
        count: Int,
    ): Array<String>

    private external fun nativeAssemble(arch: Int, mode: Int, assembly: String, address: Long): ByteArray
}
