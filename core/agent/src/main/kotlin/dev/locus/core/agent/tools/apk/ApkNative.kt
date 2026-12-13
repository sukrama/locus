package dev.locus.core.agent.tools.apk

/**
 * Native library analysis (docs/design/apk-tools.md, phase 4): an own ELF parser plus the
 * disassembly/cross-reference/CFG layer over it. Disassembly and assembly themselves come from
 * [NativeEngine] (Capstone and Keystone through JNI in core/native, passed in like the syntax
 * check is, because core/agent is a plain JVM module); everything structural — sections,
 * segments, symbols, relocations, strings, address mapping, function discovery — is parsed
 * here from the entry bytes, so it is exact and testable without the native library.
 */

/** The target architectures the native tools understand, as an APK's lib/<abi>/ folders name them. */
enum class NativeArch(val abi: String, val label: String) {
    ARM64("arm64-v8a", "ARM64 (AArch64)"),
    ARM32("armeabi-v7a", "ARM32"),
    X86_64("x86_64", "x86_64"),
    ;

    companion object {
        fun ofAbi(abi: String): NativeArch? = entries.firstOrNull { it.abi == abi }
    }
}

/** ARM32 code mode. [DEFAULT] is the only mode the other architectures have. */
enum class NativeMode { DEFAULT, ARM, THUMB }

/** One disassembled instruction, as the engine decoded it. */
class NativeInsn(
    val address: Long,
    val size: Int,
    val mnemonic: String,
    val operands: String,
    val bytes: ByteArray,
) {
    val end: Long get() = address + size
    override fun toString(): String = "0x${address.toString(16)}  $mnemonic $operands".trim()
}

/**
 * Capstone disassembly and Keystone assembly, implemented over JNI in core/native and passed
 * into the tools. Implementations throw [IllegalArgumentException] with a readable message when
 * the engine refuses (bad assembly, undecodable bytes); the tools turn that into a tool error.
 */
interface NativeEngine {
    /** At most [count] instructions decoded from [bytes] as if loaded at [address]. */
    fun disassemble(arch: NativeArch, mode: NativeMode, bytes: ByteArray, address: Long, count: Int): List<NativeInsn>

    /** The machine code for [assembly] (statements separated by ';' or newlines) at [address]. */
    fun assemble(arch: NativeArch, mode: NativeMode, assembly: String, address: Long): ByteArray
}

internal fun requireEngine(engine: NativeEngine?): NativeEngine = engine ?: throw ApkException(
    "The native disassembly/assembly engine (Capstone/Keystone) is not available in this build, " +
        "so this tool cannot run. The ELF structure tools (apk_native_inspect, apk_native_read_items, " +
        "apk_native_map_address) still work.",
)

internal fun hex(value: Long): String = "0x" + value.toString(16)

internal fun ByteArray.hexBytes(): String = joinToString("") { "%02x".format(it) }

/** Parses "0x1234", "1234" (hex with a 0x prefix, decimal without) as an address or offset. */
internal fun parseNumber(text: String, what: String): Long {
    val t = text.trim()
    val value = try {
        if (t.startsWith("0x", ignoreCase = true)) t.substring(2).toLong(16) else t.toLong()
    } catch (e: NumberFormatException) {
        throw ApkException("'$text' is not a $what. Give it as 0x1234 (hex) or 4660 (decimal).")
    }
    if (value < 0) throw ApkException("The $what must not be negative: '$text'.")
    return value
}

internal class ElfSection(
    val name: String,
    val type: Int,
    val flags: Long,
    val address: Long,
    val offset: Long,
    val size: Long,
    val link: Int,
    val info: Int,
    val align: Long,
    val entrySize: Long,
) {
    val executable: Boolean get() = flags and 0x4L != 0L
    val writable: Boolean get() = flags and 0x1L != 0L
    val allocated: Boolean get() = flags and 0x2L != 0L
    val end: Long get() = address + size
    fun containsVa(va: Long): Boolean = allocated && size > 0 && va >= address && va < end
}

internal class ElfSegment(
    val type: Int,
    val flags: Int,
    val offset: Long,
    val vaddr: Long,
    val filesz: Long,
    val memsz: Long,
    val align: Long,
) {
    val loadable: Boolean get() = type == 1
    val executable: Boolean get() = flags and 0x1 != 0
    val writable: Boolean get() = flags and 0x2 != 0
    val readable: Boolean get() = flags and 0x4 != 0
    fun containsVa(va: Long): Boolean = loadable && va >= vaddr && va < vaddr + filesz
    fun containsOffset(offset: Long): Boolean = loadable && offset >= offset0() && offset < offset0() + filesz
    private fun offset0(): Long = offset
}

internal class ElfSymbol(
    val name: String,
    val info: Int,
    val other: Int,
    val sectionIndex: Int,
    val value: Long,
    val size: Long,
    val dynamic: Boolean,
) {
    val bind: Int get() = info ushr 4
    val type: Int get() = info and 0xf
    val defined: Boolean get() = sectionIndex != 0
    /** ARM32: a function symbol with bit 0 of the value set is Thumb code. */
    val thumb: Boolean get() = type == 2 && value and 1L != 0L
    val codeAddress: Long get() = if (thumb) value and 1L.inv() else value
}

internal class ElfRelocation(
    val offset: Long,
    val type: Long,
    val symbolIndex: Long,
    val addend: Long?,
    val section: String,
)

internal class ElfFunction(
    val address: Long,
    val size: Long,
    val name: String?,
    val source: String,
    val thumb: Boolean = false,
) {
    val end: Long get() = address + size
    val label: String get() = name ?: "sub_${address.toString(16)}"
}

/**
 * One parsed ELF file (a .so entry). Parsing is defensive: every read is bounds-checked and a
 * malformed file raises [ApkException] with what was wrong, never an index crash.
 */
internal class ElfFile(val entryName: String, val bytes: ByteArray) {
    val is64: Boolean
    val littleEndian: Boolean
    val type: Int
    val machine: Int
    val entryPoint: Long
    val flags: Long
    val sections: List<ElfSection>
    val segments: List<ElfSegment>
    val dynamicSymbols: List<ElfSymbol>
    val symbols: List<ElfSymbol>
    val needed: List<String>
    val soname: String?
    val buildId: String?
    val relocations: List<ElfRelocation>
    val packedRelocations: Boolean
    val arch: NativeArch?

    init {
        if (bytes.size < 16 || bytes[0] != 0x7f.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) {
            throw ApkException("'$entryName' is not an ELF file (no ELF magic). Native tools work on .so entries; apk_list shows them.")
        }
        is64 = when (bytes[4].toInt()) {
            1 -> false
            2 -> true
            else -> throw ApkException("'$entryName' has ELF class ${bytes[4]}, neither 32-bit (1) nor 64-bit (2).")
        }
        littleEndian = when (bytes[5].toInt()) {
            1 -> true
            2 -> false
            else -> throw ApkException("'$entryName' has ELF data encoding ${bytes[5]}, neither little (1) nor big (2) endian.")
        }
        type = u16(16)
        machine = u16(18)
        arch = when (machine) {
            183 -> NativeArch.ARM64
            40 -> NativeArch.ARM32
            62 -> NativeArch.X86_64
            else -> null
        }
        entryPoint = word(24)
        val phoff = word(if (is64) 32 else 28)
        val shoff = word(if (is64) 40 else 32)
        flags = u32(if (is64) 48 else 36)
        val ehsize = u16(if (is64) 52 else 40)
        val phentsize = u16(if (is64) 54 else 42)
        var phnum = u16(if (is64) 56 else 44)
        val shentsize = u16(if (is64) 58 else 46)
        var shnum = u16(if (is64) 60 else 48)
        var shstrndx = u16(if (is64) 62 else 50)
        if (ehsize > bytes.size) throw ApkException("'$entryName' is truncated: ELF header says $ehsize bytes, file is ${bytes.size}.")
        segments = readSegments(phoff, phentsize, phnum)
        // Extended numbering: real counts live in section header 0.
        if ((shnum == 0 || shstrndx == 0xffff || phnum == 0xffff) && shoff != 0L && shentsize > 0) {
            val first = shoff.toInt()
            if (shnum == 0) shnum = word(first + if (is64) 32 else 20).toInt()
            if (shstrndx == 0xffff) shstrndx = u32(first + if (is64) 44 else 28).toInt()
            if (phnum == 0xffff) phnum = u32(first + if (is64) 40 else 24).toInt()
        }
        sections = readSections(shoff, shentsize, shnum, shstrndx)
        dynamicSymbols = readSymbols(".dynsym")
        symbols = readSymbols(".symtab")
        val dynamic = readDynamic()
        needed = dynamic.filter { it.first == 1L }.mapNotNull { dynString(it.second) }
        soname = dynamic.firstOrNull { it.first == 14L }?.let { dynString(it.second) }
        packedRelocations = dynamic.any { it.first == 0x6fffe000L || it.first == 0x6fffe001L }
        buildId = readBuildId()
        relocations = readRelocations()
    }

    val abi: String? get() = entryName.split('/').let { parts ->
        val lib = parts.indexOf("lib")
        if (lib >= 0 && lib + 1 < parts.size) parts[lib + 1] else null
    }

    val stripped: Boolean get() = sections.none { it.name == ".symtab" }

    private fun need(offset: Long, length: Long, what: String) {
        if (offset < 0 || length < 0 || offset + length > bytes.size) {
            throw ApkException("'$entryName' is truncated or malformed: $what at offset $offset ($length bytes) is outside the ${bytes.size}-byte file.")
        }
    }

    internal fun u8(offset: Int): Int {
        need(offset.toLong(), 1, "byte")
        return bytes[offset].toInt() and 0xff
    }

    internal fun u16(offset: Int): Int {
        need(offset.toLong(), 2, "halfword")
        val a = bytes[offset].toInt() and 0xff
        val b = bytes[offset + 1].toInt() and 0xff
        return if (littleEndian) a or (b shl 8) else (a shl 8) or b
    }

    internal fun u32(offset: Int): Long {
        need(offset.toLong(), 4, "word")
        var value = 0L
        for (i in 0 until 4) {
            val byte = bytes[offset + i].toLong() and 0xff
            value = if (littleEndian) value or (byte shl (8 * i)) else (value shl 8) or byte
        }
        return value
    }

    internal fun u64(offset: Int): Long {
        need(offset.toLong(), 8, "doubleword")
        var value = 0L
        for (i in 0 until 8) {
            val byte = bytes[offset + i].toLong() and 0xff
            value = if (littleEndian) value or (byte shl (8 * i)) else (value shl 8) or byte
        }
        return value
    }

    /** An address-sized word: 8 bytes in ELF64, 4 in ELF32. */
    internal fun word(offset: Int): Long = if (is64) u64(offset) else u32(offset)

    private fun readSegments(phoff: Long, phentsize: Int, phnum: Int): List<ElfSegment> {
        if (phoff == 0L || phnum == 0) return emptyList()
        val expected = if (is64) 56 else 32
        if (phentsize < expected) throw ApkException("'$entryName' program header entry size $phentsize is under $expected.")
        return (0 until phnum).map { i ->
            val at = phoff + i.toLong() * phentsize
            need(at, expected.toLong(), "program header $i")
            val o = at.toInt()
            if (is64) {
                ElfSegment(u32(o).toInt(), u32(o + 4).toInt(), u64(o + 8), u64(o + 16), u64(o + 32), u64(o + 40), u64(o + 48))
            } else {
                ElfSegment(u32(o).toInt(), u32(o + 24).toInt(), u32(o + 4), u32(o + 8), u32(o + 16), u32(o + 20), u32(o + 28))
            }
        }
    }

    private fun readSections(shoff: Long, shentsize: Int, shnum: Int, shstrndx: Int): List<ElfSection> {
        if (shoff == 0L || shnum == 0) return emptyList()
        val expected = if (is64) 64 else 40
        if (shentsize < expected) throw ApkException("'$entryName' section header entry size $shentsize is under $expected.")
        val raw = (0 until shnum).map { i ->
            val at = shoff + i.toLong() * shentsize
            need(at, expected.toLong(), "section header $i")
            val o = at.toInt()
            if (is64) {
                RawSection(u32(o), u32(o + 4).toInt(), u64(o + 8), u64(o + 16), u64(o + 24), u64(o + 32),
                    u32(o + 40).toInt(), u32(o + 44).toInt(), u64(o + 48), u64(o + 56))
            } else {
                RawSection(u32(o), u32(o + 4).toInt(), u32(o + 8), u32(o + 12), u32(o + 16), u32(o + 20),
                    u32(o + 24).toInt(), u32(o + 28).toInt(), u32(o + 32), u32(o + 36))
            }
        }
        val names = if (shstrndx in raw.indices) stringTable(raw[shstrndx]) else ByteArray(0)
        return raw.map {
            ElfSection(cString(names, it.nameOffset), it.type, it.flags, it.address, it.offset, it.size,
                it.link, it.info, it.align, it.entrySize)
        }
    }

    private class RawSection(
        val nameOffset: Long, val type: Int, val flags: Long, val address: Long, val offset: Long,
        val size: Long, val link: Int, val info: Int, val align: Long, val entrySize: Long,
    )

    private fun stringTable(section: RawSection): ByteArray {
        if (section.size == 0L) return ByteArray(0)
        need(section.offset, section.size, "string table")
        return bytes.copyOfRange(section.offset.toInt(), (section.offset + section.size).toInt())
    }

    internal fun sectionBytes(section: ElfSection): ByteArray {
        if (section.size == 0L) return ByteArray(0)
        need(section.offset, section.size, "section ${section.name}")
        return bytes.copyOfRange(section.offset.toInt(), (section.offset + section.size).toInt())
    }

    internal fun cString(table: ByteArray, offset: Long): String {
        if (offset < 0 || offset >= table.size) return ""
        var end = offset.toInt()
        while (end < table.size && table[end] != 0.toByte()) end++
        return String(table, offset.toInt(), end - offset.toInt(), Charsets.UTF_8)
    }

    private fun readSymbols(sectionName: String): List<ElfSymbol> {
        val section = sections.firstOrNull { it.name == sectionName } ?: return emptyList()
        val strings = sections.getOrNull(section.link)?.let { sectionBytes(it) } ?: ByteArray(0)
        val entrySize = if (is64) 24 else 16
        if (section.entrySize != 0L && section.entrySize < entrySize) return emptyList()
        val stride = if (section.entrySize > 0) section.entrySize.toInt() else entrySize
        val count = if (stride > 0) (section.size / stride).toInt() else 0
        return (0 until count).map { i ->
            val o = (section.offset + i.toLong() * stride).toInt()
            need(o.toLong(), entrySize.toLong(), "symbol $i in $sectionName")
            if (is64) {
                ElfSymbol(cString(strings, u32(o)), u8(o + 4), u8(o + 5), u16(o + 6), u64(o + 8), u64(o + 16),
                    sectionName == ".dynsym")
            } else {
                ElfSymbol(cString(strings, u32(o)), u8(o + 12), u8(o + 13), u16(o + 14), u32(o + 4), u32(o + 8),
                    sectionName == ".dynsym")
            }
        }
    }

    /** DT_* tag/value pairs from .dynamic, or from the PT_DYNAMIC segment when sections are gone. */
    private fun readDynamic(): List<Pair<Long, Long>> {
        val section = sections.firstOrNull { it.name == ".dynamic" }
        val segment = segments.firstOrNull { it.type == 2 }
        val offset = section?.offset ?: segment?.offset ?: return emptyList()
        val size = section?.size ?: segment?.filesz ?: return emptyList()
        val entrySize = if (is64) 16 else 8
        val out = mutableListOf<Pair<Long, Long>>()
        var at = offset
        while (at + entrySize <= offset + size && at + entrySize <= bytes.size) {
            val o = at.toInt()
            val tag = if (is64) u64(o) else u32(o).toInt().toLong()
            val value = if (is64) u64(o + 8) else u32(o + 4)
            out += tag to value
            if (tag == 0L) break
            at += entrySize
        }
        return out
    }

    private fun dynString(offset: Long): String? {
        val strings = sections.firstOrNull { it.name == ".dynstr" } ?: return null
        return cString(sectionBytes(strings), offset).ifEmpty { null }
    }

    private fun readBuildId(): String? {
        for (section in sections.filter { it.type == 7 }) { // SHT_NOTE
            val data = runCatching { sectionBytes(section) }.getOrNull() ?: continue
            var at = 0
            while (at + 12 <= data.size) {
                val namesz = noteWord(data, at)
                val descsz = noteWord(data, at + 4)
                val noteType = noteWord(data, at + 8)
                val nameAt = at + 12
                val descAt = nameAt + ((namesz + 3) and 3.inv())
                if (descAt + descsz > data.size) break
                val name = String(data, nameAt, minOf(namesz, data.size - nameAt), Charsets.UTF_8).trimEnd('\u0000')
                if (name == "GNU" && noteType == 3) {
                    return data.copyOfRange(descAt, descAt + descsz).hexBytes()
                }
                at = descAt + ((descsz + 3) and 3.inv())
            }
        }
        return null
    }

    private fun noteWord(data: ByteArray, offset: Int): Int {
        var value = 0
        for (i in 0 until 4) {
            val byte = data[offset + i].toInt() and 0xff
            value = if (littleEndian) value or (byte shl (8 * i)) else (value shl 8) or byte
        }
        return value
    }

    private fun readRelocations(): List<ElfRelocation> {
        val out = mutableListOf<ElfRelocation>()
        for (section in sections) {
            val rela = section.type == 4 // SHT_RELA
            if (!rela && section.type != 9) continue // SHT_REL
            val entrySize = if (is64) (if (rela) 24 else 16) else (if (rela) 12 else 8)
            val stride = if (section.entrySize > 0) section.entrySize.toInt() else entrySize
            if (stride < entrySize) continue
            val count = (section.size / stride).toInt()
            for (i in 0 until count) {
                val o = (section.offset + i.toLong() * stride).toInt()
                if (o + entrySize > bytes.size) break
                if (is64) {
                    val info = u64(o + 8)
                    out += ElfRelocation(u64(o), info and 0xffffffffL, info ushr 32,
                        if (rela) u64(o + 16) else null, section.name)
                } else {
                    val info = u32(o + 4)
                    out += ElfRelocation(u32(o), info and 0xffL, info ushr 8,
                        if (rela) u32(o + 8).toInt().toLong() else null, section.name)
                }
            }
        }
        return out
    }

    fun section(name: String): ElfSection? = sections.firstOrNull { it.name == name }

    fun sectionAtVa(va: Long): ElfSection? = sections.firstOrNull { it.containsVa(va) }

    fun vaToOffset(va: Long): Long? {
        sectionAtVa(va)?.let { return it.offset + (va - it.address) }
        segments.firstOrNull { it.containsVa(va) }?.let { return it.offset + (va - it.vaddr) }
        return null
    }

    fun offsetToVa(offset: Long): Long? {
        sections.firstOrNull { it.allocated && it.size > 0 && offset >= it.offset && offset < it.offset + it.size }
            ?.let { return it.address + (offset - it.offset) }
        segments.firstOrNull { it.containsOffset(offset) }?.let { return it.vaddr + (offset - it.offset) }
        return null
    }

    fun bytesAtVa(va: Long, length: Int): ByteArray? {
        val offset = vaToOffset(va) ?: return null
        if (offset < 0 || offset >= bytes.size) return null
        val end = minOf(bytes.size.toLong(), offset + length)
        return bytes.copyOfRange(offset.toInt(), end.toInt())
    }

    fun cStringAtVa(va: Long, maxLength: Int = 256): String? {
        val offset = vaToOffset(va) ?: return null
        if (offset < 0 || offset >= bytes.size) return null
        var end = offset.toInt()
        val limit = minOf(bytes.size, end + maxLength)
        while (end < limit && bytes[end] != 0.toByte()) end++
        if (end == offset.toInt() || end - offset.toInt() < 2) return null
        val text = String(bytes, offset.toInt(), end - offset.toInt(), Charsets.UTF_8)
        return text.takeIf { s -> s.all { it.code in 0x20..0x7e || it == '\t' } }
    }

    val allSymbols: List<ElfSymbol> get() = symbols + dynamicSymbols

    fun symbol(name: String): ElfSymbol? =
        allSymbols.firstOrNull { it.name == name && it.defined }
            ?: allSymbols.firstOrNull { it.name == name }

    fun symbolAt(va: Long): ElfSymbol? =
        allSymbols.filter { it.defined && it.codeAddress == va && it.name.isNotEmpty() }
            .minByOrNull { if (it.dynamic) 1 else 0 }

    fun symbolContaining(va: Long): ElfSymbol? =
        allSymbols.filter {
            it.defined && it.size > 0 && it.name.isNotEmpty() && va >= it.codeAddress && va < it.codeAddress + it.size
        }.minByOrNull { it.size }

    /** Functions from symbols, .eh_frame FDEs and ARM .ARM.exidx, merged by address. */
    fun functions(): List<ElfFunction> {
        val byAddress = LinkedHashMap<Long, ElfFunction>()
        fun add(function: ElfFunction) {
            val existing = byAddress[function.address]
            if (existing == null || (existing.name == null && function.name != null) ||
                (existing.size == 0L && function.size > 0)
            ) {
                byAddress[function.address] = ElfFunction(
                    function.address,
                    maxOf(existing?.size ?: 0, function.size),
                    function.name ?: existing?.name,
                    function.source,
                    function.thumb || (existing?.thumb ?: false),
                )
            }
        }
        for (symbol in allSymbols) {
            if (symbol.type == 2 && symbol.defined && symbol.value != 0L && symbol.name.isNotEmpty()) {
                add(ElfFunction(symbol.codeAddress, symbol.size, symbol.name,
                    if (symbol.dynamic) "dynsym" else "symtab", symbol.thumb))
            }
        }
        ehFrameFunctions().forEach(::add)
        exidxFunctions().forEach(::add)
        // Sizes for symbol-only entries: distance to the next function in the same section.
        val sorted = byAddress.values.sortedBy { it.address }
        return sorted.mapIndexed { i, function ->
            if (function.size > 0) function else {
                val next = sorted.getOrNull(i + 1)?.address
                val section = sectionAtVa(function.address)
                val end = minOf(next ?: Long.MAX_VALUE, section?.end ?: Long.MAX_VALUE)
                if (end > function.address && end != Long.MAX_VALUE) {
                    ElfFunction(function.address, end - function.address, function.name, function.source, function.thumb)
                } else {
                    function
                }
            }
        }
    }

    private fun ehFrameFunctions(): List<ElfFunction> {
        val section = section(".eh_frame") ?: return emptyList()
        val data = runCatching { sectionBytes(section) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ElfFunction>()
        var at = 0
        var cieAugmentation: String? = null
        var cieFdeEncoding = 0xff // DW_EH_PE_omit
        while (at + 4 <= data.size) {
            var length = noteWord(data, at).toLong() and 0xffffffffL
            var header = 4
            if (length == 0xffffffffL) {
                if (at + 12 > data.size) break
                length = u64In(data, at + 4)
                header = 12
            }
            if (length == 0L || at + header + length > data.size) break
            val bodyAt = at + header
            val cieId = if (header == 12) u64In(data, bodyAt) else noteWord(data, bodyAt).toLong() and 0xffffffffL
            val fieldsAt = bodyAt + if (header == 12) 8 else 4
            if (cieId == 0L) {
                // CIE: version, augmentation string, then (v3) address/segment sizes, uleb code/data
                // alignment, sleb return register, and for "zR" an augmentation data block whose
                // last byte is the FDE pointer encoding.
                cieAugmentation = null
                cieFdeEncoding = 0xff
                if (fieldsAt < data.size) {
                    val version = data[fieldsAt].toInt() and 0xff
                    var p = fieldsAt + 1
                    val augStart = p
                    while (p < data.size && data[p] != 0.toByte()) p++
                    cieAugmentation = String(data, augStart, p - augStart, Charsets.UTF_8)
                    p++
                    if (version >= 3) p += 2
                    p = skipUleb(data, p)
                    p = skipSleb(data, p)
                    p++ // return address register (uleb in v3, byte before; close enough for zR scan below)
                    if (cieAugmentation.startsWith("z") && p < data.size) {
                        val augLength = readUleb(data, p)
                        val augDataAt = augLength.second
                        if (augLength.first > 0 && augDataAt + augLength.first <= data.size) {
                            // Personality encoding/pointer may precede the FDE encoding; the FDE
                            // encoding is the byte the augmentation letters leave last for "zR".
                            cieFdeEncoding = data[augDataAt + augLength.first.toInt() - 1].toInt() and 0xff
                        }
                    }
                }
            } else if (cieFdeEncoding != 0xff) {
                val pc = readEncodedPointer(data, fieldsAt, cieFdeEncoding, section.address + fieldsAt)
                if (pc != null) {
                    val rangeAt = fieldsAt + encodedSize(cieFdeEncoding)
                    val range = readEncodedPointer(data, rangeAt, cieFdeEncoding and 0x0f, 0)
                    if (range != null && range > 0) {
                        out += ElfFunction(pc and 1L.inv(), range, null, "eh_frame", pc and 1L != 0L)
                    }
                }
            }
            at += header + length.toInt()
        }
        return out
    }

    private fun u64In(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 8) {
            val byte = data[offset + i].toLong() and 0xff
            value = if (littleEndian) value or (byte shl (8 * i)) else (value shl 8) or byte
        }
        return value
    }

    private fun readUleb(data: ByteArray, offset: Int): Pair<Long, Int> {
        var value = 0L
        var shift = 0
        var at = offset
        while (at < data.size && shift < 64) {
            val byte = data[at].toInt() and 0xff
            value = value or ((byte and 0x7f).toLong() shl shift)
            at++
            if (byte and 0x80 == 0) break
            shift += 7
        }
        return value to at
    }

    private fun skipUleb(data: ByteArray, offset: Int): Int = readUleb(data, offset).second

    private fun skipSleb(data: ByteArray, offset: Int): Int {
        var at = offset
        while (at < data.size && data[at].toInt() and 0x80 != 0) at++
        return minOf(at + 1, data.size)
    }

    private fun encodedSize(encoding: Int): Int = when (encoding and 0x0f) {
        0x02 -> 2 // udata2
        0x03 -> 4 // udata4
        0x04 -> 8 // udata8
        0x0a -> 2 // sdata2
        0x0b -> 4 // sdata4
        0x0c -> 8 // sdata8
        else -> if (is64) 8 else 4 // absptr
    }

    private fun readEncodedPointer(data: ByteArray, offset: Int, encoding: Int, pcrelBase: Long): Long? {
        val size = encodedSize(encoding)
        if (offset + size > data.size) return null
        var value = 0L
        for (i in 0 until size) {
            val byte = data[offset + i].toLong() and 0xff
            value = if (littleEndian) value or (byte shl (8 * i)) else (value shl 8) or byte
        }
        // Sign-extend the signed formats.
        if (encoding and 0x0f in 0x0a..0x0c && size < 8) {
            val shift = 64 - size * 8
            value = (value shl shift) shr shift
        }
        return when (encoding and 0x70) {
            0x10 -> pcrelBase + value // DW_EH_PE_pcrel
            0x00 -> value // DW_EH_PE_absptr
            else -> null // datarel/textrel/funcrel need a base this parser does not guess
        }
    }

    private fun exidxFunctions(): List<ElfFunction> {
        val section = section(".ARM.exidx") ?: return emptyList()
        val data = runCatching { sectionBytes(section) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ElfFunction>()
        var at = 0
        while (at + 8 <= data.size) {
            val prel31 = noteWord(data, at)
            // PREL31: sign-extended 31-bit offset from this entry's own address.
            val offset = (prel31 shl 1) shr 1
            val address = section.address + at + offset
            if (address > 0) out += ElfFunction(address and 1L.inv(), 0, null, "ARM.exidx", address and 1L != 0L)
            at += 8
        }
        return out
    }

    /** Printable ASCII/UTF-8 strings of at least [minLength] in allocated non-executable sections. */
    fun strings(minLength: Int = 4): List<Pair<Long, String>> {
        val out = mutableListOf<Pair<Long, String>>()
        for (section in sections) {
            if (!section.allocated || section.size == 0L || section.type == 8) continue // skip NOBITS
            val data = runCatching { sectionBytes(section) }.getOrNull() ?: continue
            var start = -1
            for (i in data.indices) {
                val byte = data[i].toInt() and 0xff
                if (byte in 0x20..0x7e || byte == 0x09) {
                    if (start < 0) start = i
                } else {
                    if (start >= 0 && i - start >= minLength) {
                        out += (section.address + start) to String(data, start, i - start, Charsets.UTF_8)
                    }
                    start = -1
                }
            }
            if (start >= 0 && data.size - start >= minLength) {
                out += (section.address + start) to String(data, start, data.size - start, Charsets.UTF_8)
            }
        }
        return out
    }
}

/** Resolves a library argument (full entry, file name, or bare "foo" for libfoo.so) to an entry. */
internal fun ApkSession.nativeEntry(library: String): ApkEntryInfo {
    checkOpen()
    val candidates = entries.filter { it.name.endsWith(".so") }
    if (candidates.isEmpty()) {
        throw ApkException("$displayPath has no native libraries (no lib/<abi>/*.so entries).")
    }
    entries.firstOrNull { it.name == library }?.let { return it }
    val byName = candidates.filter {
        val file = it.name.substringAfterLast('/')
        file == library || file == "lib$library.so" || file.removeSuffix(".so") == library
    }
    return when {
        byName.size == 1 -> byName[0]
        byName.size > 1 -> throw ApkException(
            "'$library' matches ${byName.size} libraries: ${byName.joinToString { it.name }}. Give the full entry name.",
        )
        else -> throw ApkException(
            "No native library '$library' in $displayPath. Libraries: " +
                candidates.take(40).joinToString { it.name } +
                if (candidates.size > 40) " … and ${candidates.size - 40} more (apk_list prefix lib/)." else ".",
        )
    }
}

private const val MAX_NATIVE_BYTES = 128L * 1024 * 1024

internal fun ApkSession.elf(library: String): ElfFile {
    val info = nativeEntry(library)
    return ElfFile(info.name, entryBytes(info.name, MAX_NATIVE_BYTES))
}

private fun ElfFile.archLabel(): String = arch?.label ?: "machine $machine (unsupported by the native tools)"

private fun symbolKind(symbol: ElfSymbol): String = when (symbol.type) {
    1 -> "object"
    2 -> "function"
    3 -> "section"
    4 -> "file"
    6 -> "tls"
    10 -> "ifunc"
    else -> "type${symbol.type}"
}

private fun bindLabel(bind: Int): String = when (bind) {
    0 -> "local"
    1 -> "global"
    2 -> "weak"
    else -> "bind$bind"
}

internal fun ApkSession.nativeInspect(library: String): List<String> {
    val elf = elf(library)
    val lines = mutableListOf<String>()
    lines += "${elf.entryName} (${elf.bytes.size} bytes)"
    lines += "ELF${if (elf.is64) 64 else 32} ${if (elf.littleEndian) "little" else "big"}-endian, " +
        "${elf.archLabel()}${elf.abi?.let { ", ABI $it" } ?: ""}, type ${elf.type} " +
        "(${when (elf.type) { 2 -> "executable"; 3 -> "shared object"; 1 -> "relocatable"; else -> "other" }})"
    if (elf.entryPoint != 0L) lines += "entry point: ${hex(elf.entryPoint)}"
    elf.soname?.let { lines += "SONAME: $it" }
    elf.buildId?.let { lines += "build-id: $it" }
    lines += if (elf.stripped) {
        "stripped: no .symtab (${elf.dynamicSymbols.count { it.name.isNotEmpty() }} dynamic symbols)"
    } else {
        "not stripped: .symtab present (${elf.symbols.count { it.name.isNotEmpty() }} symbols, " +
            "${elf.dynamicSymbols.count { it.name.isNotEmpty() }} dynamic)"
    }
    if (elf.needed.isNotEmpty()) lines += "needed libraries: ${elf.needed.joinToString(", ")}"
    val exported = elf.dynamicSymbols.filter { it.defined && it.name.isNotEmpty() && it.bind != 0 }
    val imported = elf.dynamicSymbols.filter { !it.defined && it.name.isNotEmpty() }
    lines += "dynamic symbols: ${exported.size} exported, ${imported.size} imported"
    val functions = elf.functions()
    lines += "functions found: ${functions.size} (symbols, .eh_frame, .ARM.exidx; apk_native_read_items kind=functions lists them)"
    lines += "relocations: ${elf.relocations.size}" +
        if (elf.packedRelocations) " plus Android packed relocations (not decoded)" else ""
    lines += ""
    lines += "Sections (${elf.sections.size}): name, address, offset, size, flags"
    for (section in elf.sections) {
        if (section.name.isEmpty() && section.size == 0L) continue
        val flags = buildString {
            if (section.allocated) append('A')
            if (section.writable) append('W')
            if (section.executable) append('X')
        }
        lines += "  ${section.name.padEnd(24)} ${hex(section.address)}  off ${hex(section.offset)}  " +
            "${section.size} bytes  $flags"
    }
    lines += ""
    lines += "Segments (${elf.segments.size}): type, offset, vaddr, file size, memory size, flags"
    for (segment in elf.segments) {
        val flags = buildString {
            append(if (segment.readable) 'R' else '-')
            append(if (segment.writable) 'W' else '-')
            append(if (segment.executable) 'X' else '-')
        }
        lines += "  type ${segment.type}  off ${hex(segment.offset)}  vaddr ${hex(segment.vaddr)}  " +
            "filesz ${segment.filesz}  memsz ${segment.memsz}  $flags  align ${hex(segment.align)}"
    }
    val initArray = elf.section(".init_array")
    if (initArray != null && initArray.size > 0) {
        lines += ""
        lines += ".init_array (${initArray.size / if (elf.is64) 8 else 4} constructor(s)):"
        lines += pointerList(elf, initArray).map { "  $it" }
    }
    val jni = exported.filter { it.name.startsWith("Java_") || it.name == "JNI_OnLoad" }
    if (jni.isNotEmpty()) {
        lines += ""
        lines += "JNI entry points (${jni.size}):"
        jni.take(100).forEach { lines += "  ${hex(it.codeAddress)}  ${it.name}" }
        if (jni.size > 100) lines += "  … and ${jni.size - 100} more (apk_native_read_items kind=symbols)"
    }
    return lines
}

private fun pointerList(elf: ElfFile, section: ElfSection): List<String> {
    val data = runCatching { elf.sectionBytes(section) }.getOrNull() ?: return emptyList()
    val size = if (elf.is64) 8 else 4
    val out = mutableListOf<String>()
    var at = 0
    while (at + size <= data.size) {
        var value = 0L
        for (i in 0 until size) {
            val byte = data[at + i].toLong() and 0xff
            value = if (elf.littleEndian) value or (byte shl (8 * i)) else (value shl 8) or byte
        }
        val symbol = elf.symbolAt(value and 1L.inv())?.name
        out += hex(value) + (symbol?.let { "  $it" } ?: "")
        at += size
    }
    return out
}

internal fun ApkSession.nativeReadItems(library: String, kind: String, contains: String?, maxResults: Int): List<String> {
    val elf = elf(library)
    val filter = contains?.lowercase()
    fun keep(text: String): Boolean = filter == null || text.lowercase().contains(filter)
    val lines = mutableListOf<String>()
    when (kind) {
        "strings" -> {
            val strings = elf.strings().filter { keep(it.second) }
            lines += "${strings.size} string(s) in ${elf.entryName}" +
                (contains?.let { " containing \"$it\"" } ?: "") + " (address, text):"
            strings.take(maxResults).forEach { (address, text) ->
                lines += "  ${hex(address)}  ${text.take(200)}"
            }
            if (strings.size > maxResults) lines += "… stopped at $maxResults. Narrow with contains or raise max_results."
        }
        "symbols" -> {
            val symbols = elf.allSymbols.filter { it.name.isNotEmpty() && keep(it.name) }
                .distinctBy { it.name to it.value }
                .sortedBy { it.codeAddress }
            lines += "${symbols.size} symbol(s) in ${elf.entryName}" +
                (contains?.let { " containing \"$it\"" } ?: "") + " (address, size, kind, bind, name):"
            symbols.take(maxResults).forEach { symbol ->
                lines += "  ${if (symbol.defined) hex(symbol.codeAddress) else "undef"}  ${symbol.size}  " +
                    "${symbolKind(symbol)}  ${bindLabel(symbol.bind)}  ${symbol.name}" +
                    if (symbol.thumb) "  [thumb]" else ""
            }
            if (symbols.size > maxResults) lines += "… stopped at $maxResults. Narrow with contains or raise max_results."
        }
        "relocations" -> {
            val relocations = elf.relocations.filter { relocation ->
                val name = elf.dynamicSymbols.getOrNull(relocation.symbolIndex.toInt())?.name.orEmpty()
                keep(name) || keep(relocation.section)
            }
            lines += "${relocations.size} relocation(s) in ${elf.entryName}" +
                (if (elf.packedRelocations) " (Android packed relocations are present and not decoded)" else "") +
                " (offset, type, symbol):"
            relocations.take(maxResults).forEach { relocation ->
                val name = elf.dynamicSymbols.getOrNull(relocation.symbolIndex.toInt())?.name
                lines += "  ${hex(relocation.offset)}  type ${relocation.type}  ${name ?: "symbol ${relocation.symbolIndex}"}" +
                    (relocation.addend?.let { "  addend ${hex(it)}" } ?: "") + "  [${relocation.section}]"
            }
            if (relocations.size > maxResults) lines += "… stopped at $maxResults. Narrow with contains or raise max_results."
        }
        "functions" -> {
            val functions = elf.functions().filter { keep(it.label) }
            lines += "${functions.size} function(s) in ${elf.entryName}" +
                (contains?.let { " containing \"$it\"" } ?: "") + " (address, size, name, source):"
            functions.take(maxResults).forEach { function ->
                lines += "  ${hex(function.address)}  ${function.size}  ${function.label}  [${function.source}]" +
                    if (function.thumb) "  [thumb]" else ""
            }
            if (functions.size > maxResults) lines += "… stopped at $maxResults. Narrow with contains or raise max_results."
        }
        else -> throw ApkException("kind must be strings, symbols, relocations or functions, not '$kind'.")
    }
    return lines
}

internal fun ApkSession.nativeMapAddress(library: String, address: String?, offset: String?): List<String> {
    val elf = elf(library)
    if ((address == null) == (offset == null)) {
        throw ApkException("Give exactly one of 'address' (virtual address) or 'offset' (file offset).")
    }
    val lines = mutableListOf<String>()
    if (address != null) {
        val va = parseNumber(address, "address")
        val fileOffset = elf.vaToOffset(va)
            ?: throw ApkException(
                "${hex(va)} is not mapped in ${elf.entryName}: no allocated section or loadable segment covers it. " +
                    "Loadable ranges: " + elf.segments.filter { it.loadable }
                    .joinToString { "${hex(it.vaddr)}..${hex(it.vaddr + it.filesz)}" } + ".",
            )
        lines += "${elf.entryName}: virtual address ${hex(va)} = file offset ${hex(fileOffset)} ($fileOffset)"
        elf.sectionAtVa(va)?.let {
            lines += "section ${it.name} (${hex(it.address)}..${hex(it.end)}, +${hex(va - it.address)} into it)"
        }
        elf.segments.firstOrNull { it.containsVa(va) }?.let {
            lines += "segment type ${it.type} vaddr ${hex(it.vaddr)} offset ${hex(it.offset)}"
        }
        elf.symbolContaining(va)?.let {
            lines += "inside symbol ${it.name} (${hex(it.codeAddress)}..${hex(it.codeAddress + it.size)}, +${hex(va - it.codeAddress)})"
        }
        elf.cStringAtVa(va)?.let { lines += "string there: \"$it\"" }
    } else {
        val fileOffset = parseNumber(offset!!, "offset")
        if (fileOffset >= elf.bytes.size) {
            throw ApkException("Offset ${hex(fileOffset)} is past the end of ${elf.entryName} (${elf.bytes.size} bytes).")
        }
        val va = elf.offsetToVa(fileOffset)
        lines += "${elf.entryName}: file offset ${hex(fileOffset)} ($fileOffset) = " +
            (va?.let { "virtual address ${hex(it)}" } ?: "not mapped at runtime (no allocated section or loadable segment covers it)")
        elf.sections.firstOrNull {
            it.size > 0 && fileOffset >= it.offset && fileOffset < it.offset + it.size
        }?.let { lines += "section ${it.name} (file ${hex(it.offset)}..${hex(it.offset + it.size)}, +${hex(fileOffset - it.offset)} into it)" }
        if (va != null) {
            elf.symbolContaining(va)?.let {
                lines += "inside symbol ${it.name} (${hex(it.codeAddress)}..${hex(it.codeAddress + it.size)}, +${hex(va - it.codeAddress)})"
            }
            elf.cStringAtVa(va)?.let { lines += "string there: \"$it\"" }
        }
    }
    return lines
}

/** Where disassembly starts: a resolved address, its mode, and how the mode was decided. */
internal class CodeTarget(val address: Long, val mode: NativeMode, val note: String, val size: Long)

/**
 * Resolves a symbol name or address argument to code. ARM32 mode comes from the symbol (Thumb
 * bit), the containing function, or $a/$t mapping symbols — never a guess: when none decides,
 * this refuses and asks for the mode argument.
 */
internal fun ElfFile.codeTarget(target: String?, modeArg: String?): CodeTarget {
    val arch = arch ?: throw ApkException(
        "$entryName is machine $machine, which the native tools do not disassemble (ARM64, ARM32 and x86_64 only).",
    )
    val requestedMode = when (modeArg?.lowercase()) {
        null, "", "auto" -> null
        "arm" -> NativeMode.ARM
        "thumb" -> NativeMode.THUMB
        else -> throw ApkException("mode must be arm, thumb or auto, not '$modeArg'.")
    }
    if (requestedMode != null && arch != NativeArch.ARM32) {
        throw ApkException("mode only applies to ARM32 libraries; $entryName is ${arch.label}.")
    }
    if (target.isNullOrBlank()) {
        throw ApkException("Give a symbol name or an address, such as \"JNI_OnLoad\" or \"0x1234\".")
    }
    val symbol = symbol(target)
    val address: Long
    val size: Long
    var symbolMode: NativeMode? = null
    var note: String
    if (symbol != null && symbol.defined) {
        address = symbol.codeAddress
        size = symbol.size
        note = "symbol ${symbol.name}"
        if (arch == NativeArch.ARM32 && symbol.type == 2) {
            symbolMode = if (symbol.thumb) NativeMode.THUMB else NativeMode.ARM
            note += if (symbol.thumb) " (Thumb, from the symbol's Thumb bit)" else " (ARM, from the symbol)"
        }
    } else if (symbol != null) {
        throw ApkException(
            "Symbol '$target' is imported by $entryName, not defined in it, so there is no code to disassemble here. " +
                "apk_native_xref finds its callers.",
        )
    } else {
        address = parseNumber(target, "address")
        val containing = symbolContaining(address)
        size = if (containing != null) containing.codeAddress + containing.size - address else 0
        note = containing?.let { "inside symbol ${it.name}" } ?: "address"
        if (arch == NativeArch.ARM32) {
            if (address and 1L != 0L) {
                symbolMode = NativeMode.THUMB
                note += " (Thumb, from address bit 0)"
            } else {
                val function = functions().firstOrNull { address >= it.address && address < it.end }
                val mapping = mappingMode(address)
                symbolMode = when {
                    function != null -> if (function.thumb) NativeMode.THUMB else NativeMode.ARM
                    else -> mapping
                }
                if (symbolMode != null) {
                    note += " (${if (symbolMode == NativeMode.THUMB) "Thumb" else "ARM"}, from " +
                        (if (function != null) "the containing function" else "mapping symbols") + ")"
                }
            }
        }
    }
    val mode = when {
        arch != NativeArch.ARM32 -> NativeMode.DEFAULT
        requestedMode != null -> requestedMode
        symbolMode != null -> symbolMode
        else -> throw ApkException(
            "Cannot tell whether ${hex(address)} in $entryName is ARM or Thumb code: no symbol, containing " +
                "function or mapping symbol decides it, and guessing would decode garbage. Re-run with mode=\"arm\" " +
                "or mode=\"thumb\" if you know, or disassemble from a symbol name instead.",
        )
    }
    return CodeTarget(address and 1L.inv(), mode, note, size)
}

/** $a/$t mapping symbols: the last one at or before [address] names the mode there. */
private fun ElfFile.mappingMode(address: Long): NativeMode? {
    val mapping = allSymbols.filter { it.name == "\$a" || it.name == "\$t" || it.name.startsWith("\$a.") || it.name.startsWith("\$t.") }
        .filter { it.codeAddress <= address }
        .maxByOrNull { it.codeAddress } ?: return null
    return if (mapping.name.startsWith("\$t")) NativeMode.THUMB else NativeMode.ARM
}

private val BRANCH_MNEMONICS = setOf(
    "b", "bl", "bx", "blx", "cbz", "cbnz", "tbz", "tbnz", "jmp", "call", "je", "jne", "jz", "jnz",
    "ja", "jb", "jae", "jbe", "jg", "jl", "jge", "jle", "jo", "jno", "js", "jns", "jp", "jnp",
    "loop", "loope", "loopne",
)

internal fun isBranch(insn: NativeInsn): Boolean {
    val mnemonic = insn.mnemonic.lowercase()
    return mnemonic in BRANCH_MNEMONICS || mnemonic.startsWith("b.") ||
        (mnemonic.length > 1 && mnemonic[0] == 'b' && mnemonic.substring(1) in ARM_CONDITIONS)
}

private val ARM_CONDITIONS = setOf(
    "eq", "ne", "cs", "hs", "cc", "lo", "mi", "pl", "vs", "vc", "hi", "ls", "ge", "lt", "gt", "le", "al",
)

internal fun isReturn(insn: NativeInsn): Boolean {
    val mnemonic = insn.mnemonic.lowercase()
    val operands = insn.operands.lowercase().replace(" ", "")
    return mnemonic == "ret" || mnemonic == "eret" ||
        (mnemonic == "bx" && operands == "lr") ||
        (mnemonic == "pop" && "pc" in operands) ||
        (mnemonic == "mov" && operands == "pc,lr") ||
        (mnemonic == "ldr" && operands.startsWith("pc,"))
}

/** The direct branch/call target an instruction names, when it has one. */
internal fun branchTarget(insn: NativeInsn): Long? {
    if (!isBranch(insn)) return null
    val match = Regex("#(0x[0-9a-fA-F]+)").find(insn.operands)
        ?: Regex("(?:^|\\s)(0x[0-9a-fA-F]+)\\s*$").find(insn.operands)
        ?: return null
    return match.groupValues[1].removePrefix("0x").toLongOrNull(16)
}

/** Annotates an instruction with the symbol/string its operands point at, when resolvable. */
internal fun ElfFile.annotate(insn: NativeInsn, adrpPage: Long?): String {
    val notes = mutableListOf<String>()
    branchTarget(insn)?.let { target ->
        symbolAt(target)?.let { notes += it.name }
            ?: symbolContaining(target)?.let { notes += "${it.name}+${hex(target - it.codeAddress)}" }
    }
    adrpPage?.let { page ->
        val imm = Regex("#(0x[0-9a-fA-F]+|\\d+)").findAll(insn.operands).lastOrNull()
            ?.groupValues?.get(1)?.let { if (it.startsWith("0x")) it.substring(2).toLongOrNull(16) else it.toLongOrNull() }
        if (imm != null) {
            val target = page + imm
            cStringAtVa(target)?.let { notes += "\"$it\"" }
                ?: symbolAt(target)?.let { notes += it.name }
        }
    }
    if (insn.mnemonic.lowercase() == "adrp") {
        Regex("#(0x[0-9a-fA-F]+)").find(insn.operands)?.groupValues?.get(1)
            ?.removePrefix("0x")?.toLongOrNull(16)?.let { page ->
                cStringAtVa(page)?.let { notes += "\"$it\"…" }
            }
    }
    // x86_64 RIP-relative and ARM literal loads name a data address indirectly.
    ripRelativeTarget(insn)?.let { target ->
        cStringAtVa(target)?.let { notes += "\"$it\"" }
            ?: symbolAt(target)?.let { notes += it.name }
    }
    return if (notes.isEmpty()) "" else "  ; " + notes.joinToString(", ")
}

internal fun ripRelativeTarget(insn: NativeInsn): Long? {
    val match = Regex("\\[rip\\s*([+-])\\s*(0x[0-9a-fA-F]+|\\d+)\\]").find(insn.operands) ?: return null
    val displacement = match.groupValues[2].let {
        if (it.startsWith("0x")) it.substring(2).toLongOrNull(16) else it.toLongOrNull()
    } ?: return null
    return insn.end + if (match.groupValues[1] == "-") -displacement else displacement
}

/** Disassembles [count] instructions at [target], annotating references. */
internal fun ApkSession.nativeDisassemble(
    engine: NativeEngine?,
    library: String,
    target: String?,
    count: Int,
    modeArg: String?,
): List<String> {
    val elf = elf(library)
    val arch = elf.arch ?: throw ApkException(
        "${elf.entryName} is machine ${elf.machine}, which the native tools do not disassemble (ARM64, ARM32 and x86_64 only).",
    )
    val code = elf.codeTarget(target, modeArg)
    val bytes = elf.bytesAtVa(code.address, count * 16)
        ?: throw ApkException(
            "${hex(code.address)} is not mapped in ${elf.entryName}. apk_native_map_address shows the mapped ranges.",
        )
    val insns = try {
        requireEngine(engine).disassemble(arch, code.mode, bytes, code.address, count)
    } catch (e: IllegalArgumentException) {
        throw ApkException("Disassembly failed at ${hex(code.address)} in ${elf.entryName}: ${e.message}")
    }
    if (insns.isEmpty()) {
        throw ApkException("No instructions decoded at ${hex(code.address)} in ${elf.entryName} — the bytes there may not be ${arch.label} code.")
    }
    val lines = mutableListOf(
        "${elf.entryName} ${arch.label} disassembly at ${hex(code.address)} (${code.note}" +
            (if (code.size > 0) ", ${code.size} bytes of symbol" else "") + "):",
    )
    var adrpPage: Long? = null
    var adrpRegister: String? = null
    for (insn in insns) {
        val mnemonic = insn.mnemonic.lowercase()
        val page = if (mnemonic == "add" || mnemonic.startsWith("ldr") || mnemonic.startsWith("str")) {
            val source = insn.operands.split(',').getOrNull(1)?.trim()?.trim('[', ']')
            if (source != null && source == adrpRegister) adrpPage else null
        } else {
            null
        }
        lines += "  ${hex(insn.address)}  ${insn.bytes.hexBytes().padEnd(16)}  ${insn.mnemonic} ${insn.operands}".trimEnd() +
            elf.annotate(insn, page)
        if (mnemonic == "adrp") {
            adrpRegister = insn.operands.substringBefore(',').trim()
            adrpPage = Regex("#(0x[0-9a-fA-F]+)").find(insn.operands)?.groupValues?.get(1)
                ?.removePrefix("0x")?.toLongOrNull(16)
        }
    }
    if (insns.size == count) lines += "… $count instructions shown; raise count or start later for more."
    return lines
}

/** Every instruction in executable sections, for xref scans. Bounded, with the bound reported. */
private class CodeScan(val insns: List<NativeInsn>, val truncated: Boolean, val modeNote: String)

private fun ElfFile.scanCode(engine: NativeEngine, maxInstructions: Int): CodeScan {
    val arch = arch ?: throw ApkException(
        "$entryName is machine $machine, which the native tools do not disassemble (ARM64, ARM32 and x86_64 only).",
    )
    val out = mutableListOf<NativeInsn>()
    var truncated = false
    var unknownModeSections = 0
    for (section in sections.filter { it.executable && it.allocated && it.size > 0 }) {
        if (out.size >= maxInstructions) { truncated = true; break }
        val data = runCatching { sectionBytes(section) }.getOrNull() ?: continue
        // ARM32 sections mix ARM and Thumb; walk function by function so each gets its own mode.
        val ranges: List<Pair<Long, NativeMode>> = if (arch == NativeArch.ARM32) {
            val functions = functions().filter { it.address >= section.address && it.address < section.end }
            if (functions.isEmpty()) {
                unknownModeSections++
                emptyList()
            } else {
                functions.map { it.address to if (it.thumb) NativeMode.THUMB else NativeMode.ARM }
            }
        } else {
            listOf(section.address to NativeMode.DEFAULT)
        }
        for ((start, mode) in ranges) {
            if (out.size >= maxInstructions) { truncated = true; break }
            val offset = (start - section.address).toInt()
            if (offset < 0 || offset >= data.size) continue
            val remaining = maxInstructions - out.size
            val decoded = try {
                engine.disassemble(arch, mode, data.copyOfRange(offset, data.size), start, remaining)
            } catch (e: IllegalArgumentException) {
                emptyList()
            }
            out += decoded
            if (decoded.size >= remaining) truncated = true
        }
    }
    val note = when {
        arch != NativeArch.ARM32 -> ""
        unknownModeSections > 0 ->
            " $unknownModeSections executable section(s) had no known functions, so their ARM/Thumb mode is " +
                "undetermined and they were not scanned."
        else -> " ARM32 code was scanned function by function, each in its own ARM/Thumb mode."
    }
    return CodeScan(out, truncated, note)
}

internal fun ApkSession.nativeXref(
    engine: NativeEngine?,
    library: String,
    target: String,
    maxResults: Int,
): List<String> {
    val elf = elf(library)
    val arch = elf.arch ?: throw ApkException(
        "${elf.entryName} is machine ${elf.machine}, which the native tools do not analyse (ARM64, ARM32 and x86_64 only).",
    )
    // Resolve the target: symbol name, string:exact text, or an address.
    val targetAddress: Long
    val targetLabel: String
    when {
        target.startsWith("string:") -> {
            val text = target.removePrefix("string:")
            val hits = elf.strings().filter { it.second == text }
            if (hits.isEmpty()) {
                val near = elf.strings().filter { it.second.contains(text, ignoreCase = true) }.take(20)
                throw ApkException(
                    "No string exactly \"$text\" in ${elf.entryName}." +
                        if (near.isEmpty()) "" else " Strings containing it: " +
                            near.joinToString { "\"${it.second.take(60)}\" at ${hex(it.first)}" } + ".",
                )
            }
            targetAddress = hits[0].first
            targetLabel = "string \"$text\" at ${hex(targetAddress)}" +
                if (hits.size > 1) " (${hits.size} copies; references to the first are shown)" else ""
        }
        elf.symbol(target) != null -> {
            val symbol = elf.symbol(target)!!
            targetAddress = symbol.codeAddress
            targetLabel = "symbol $target" + if (symbol.defined) " at ${hex(targetAddress)}" else " (imported)"
        }
        else -> {
            targetAddress = parseNumber(target, "address")
            targetLabel = "address ${hex(targetAddress)}" +
                (elf.symbolAt(targetAddress)?.let { " (${it.name})" } ?: "")
        }
    }
    // Branching to a PLT stub is calling the imported symbol it resolves: map stub -> symbol.
    // ARM64 and x86_64 PLT entries are 16 bytes after the PLT0 header entry, in .rela.plt order.
    val pltStubs = mutableMapOf<Long, String>()
    val plt = elf.section(".plt")
    if (plt != null && (arch == NativeArch.ARM64 || arch == NativeArch.X86_64)) {
        elf.relocations.filter { it.section == ".rela.plt" || it.section == ".rel.plt" }
            .forEachIndexed { index, relocation ->
                val name = elf.dynamicSymbols.getOrNull(relocation.symbolIndex.toInt())?.name
                if (!name.isNullOrEmpty()) pltStubs[plt.address + 16L * (index + 1)] = name
            }
    }
    val scan = elf.scanCode(requireEngine(engine), MAX_SCAN_INSTRUCTIONS)
    val sites = mutableListOf<String>()
    var adrpPage: Long? = null
    var adrpRegister: String? = null
    var adrpAt: Long = 0
    for (insn in scan.insns) {
        val mnemonic = insn.mnemonic.lowercase()
        var hit: String? = null
        branchTarget(insn)?.let {
            if (it == targetAddress) hit = "branch/call"
            else if (pltStubs[it] == target) hit = "call through PLT stub ${hex(it)}"
        }
        if (hit == null && (mnemonic == "add" || mnemonic.startsWith("ldr") || mnemonic.startsWith("str"))) {
            val source = insn.operands.split(',').getOrNull(1)?.trim()?.trim('[', ']')
            if (source != null && source == adrpRegister && adrpPage != null) {
                val imm = Regex("#(0x[0-9a-fA-F]+|\\d+)").findAll(insn.operands).lastOrNull()
                    ?.groupValues?.get(1)?.let { if (it.startsWith("0x")) it.substring(2).toLongOrNull(16) else it.toLongOrNull() }
                if (imm != null && adrpPage + imm == targetAddress) {
                    hit = "adrp+${mnemonic} data reference (adrp at ${hex(adrpAt)})"
                }
            }
        }
        if (hit == null) {
            ripRelativeTarget(insn)?.let { if (it == targetAddress) hit = "rip-relative data reference" }
        }
        if (hit == null && arch == NativeArch.ARM32 && mnemonic.startsWith("ldr")) {
            // ARM/Thumb literal load: ldr rX, [pc, #imm] reads a word that often holds the address.
            val imm = Regex("\\[pc,\\s*#(-?0x[0-9a-fA-F]+|-?\\d+)\\]").find(insn.operands)?.groupValues?.get(1)
            if (imm != null) {
                val displacement = imm.removePrefix("-").let {
                    if (it.startsWith("0x")) it.substring(2).toLongOrNull(16) else it.toLongOrNull()
                }
                if (displacement != null) {
                    val pcBase = (insn.address + 8) and 3L.inv()
                    val literalAt = pcBase + if (imm.startsWith("-")) -displacement else displacement
                    val word = elf.bytesAtVa(literalAt, 4)
                    if (word != null && word.size == 4) {
                        var value = 0L
                        for (i in 0 until 4) {
                            val byte = word[i].toLong() and 0xff
                            value = if (elf.littleEndian) value or (byte shl (8 * i)) else (value shl 8) or byte
                        }
                        if ((value and 1L.inv()) == targetAddress) hit = "literal load of the address (pool at ${hex(literalAt)})"
                    }
                }
            }
        }
        if (hit != null) {
            val owner = elf.symbolContaining(insn.address)?.name
                ?: elf.functions().firstOrNull { insn.address >= it.address && insn.address < it.end }?.label
            sites += "  ${hex(insn.address)}  ${insn.mnemonic} ${insn.operands}  [$hit]" +
                (owner?.let { "  in $it" } ?: "")
        }
        if (mnemonic == "adrp") {
            adrpRegister = insn.operands.substringBefore(',').trim()
            adrpPage = Regex("#(0x[0-9a-fA-F]+)").find(insn.operands)?.groupValues?.get(1)
                ?.removePrefix("0x")?.toLongOrNull(16)
            adrpAt = insn.address
        }
    }
    // GOT/PLT and relocation references to the symbol.
    val relocationSites = elf.relocations.filter { relocation ->
        elf.dynamicSymbols.getOrNull(relocation.symbolIndex.toInt())?.name == target ||
            relocation.offset == targetAddress
    }.map { relocation ->
        val name = elf.dynamicSymbols.getOrNull(relocation.symbolIndex.toInt())?.name
        "  ${hex(relocation.offset)}  relocation type ${relocation.type}" +
            (name?.let { " for $it" } ?: "") + "  [${relocation.section}]"
    }
    val lines = mutableListOf<String>()
    lines += "References to $targetLabel in ${elf.entryName}: ${sites.size + relocationSites.size} site(s)"
    lines += sites.take(maxResults)
    lines += relocationSites.take(maxOf(0, maxResults - sites.size))
    if (sites.size + relocationSites.size > maxResults) {
        lines += "… stopped at $maxResults sites. Raise max_results for more."
    }
    if (sites.isEmpty() && relocationSites.isEmpty()) {
        lines += "  none found by direct branch, adrp-pair, rip-relative, literal-load or relocation scan."
    }
    lines += "Limits: indirect calls through registers/function pointers, computed addresses and " +
        "references from data tables are not found; this is a direct-reference scan, not a full analysis." +
        scan.modeNote +
        if (scan.truncated) " The scan stopped at $MAX_SCAN_INSTRUCTIONS instructions; later code was not scanned." else ""
    return lines
}

private const val MAX_SCAN_INSTRUCTIONS = 2_000_000

internal fun ApkSession.nativeFunctionCfg(
    engine: NativeEngine?,
    library: String,
    target: String?,
    modeArg: String?,
): List<String> {
    val elf = elf(library)
    val arch = elf.arch ?: throw ApkException(
        "${elf.entryName} is machine ${elf.machine}, which the native tools do not disassemble (ARM64, ARM32 and x86_64 only).",
    )
    val code = elf.codeTarget(target, modeArg)
    val size = when {
        code.size > 0 -> code.size
        else -> elf.functions().firstOrNull { it.address == code.address }?.size ?: 0
    }
    if (size <= 0) {
        throw ApkException(
            "No size is known for the function at ${hex(code.address)} in ${elf.entryName} (no symbol size, " +
                ".eh_frame range or .ARM.exidx entry), so its extent — and CFG — cannot be determined. " +
                "Disassemble it with apk_native_disassemble instead, or name a sized symbol.",
        )
    }
    val bytes = elf.bytesAtVa(code.address, size.toInt())
        ?: throw ApkException("${hex(code.address)} is not mapped in ${elf.entryName}.")
    val insns = try {
        requireEngine(engine).disassemble(arch, code.mode, bytes, code.address, Int.MAX_VALUE / 4)
    } catch (e: IllegalArgumentException) {
        throw ApkException("Disassembly failed at ${hex(code.address)} in ${elf.entryName}: ${e.message}")
    }.filter { it.address < code.address + size }
    if (insns.isEmpty()) {
        throw ApkException("No instructions decoded in the function at ${hex(code.address)} in ${elf.entryName}.")
    }
    val byAddress = insns.associateBy { it.address }
    val leaders = sortedSetOf(code.address)
    for (insn in insns) {
        branchTarget(insn)?.let { if (it in byAddress) leaders += it }
        if ((isBranch(insn) || isReturn(insn)) && insn.end in byAddress) leaders += insn.end
    }
    val leaderList = leaders.toList()
    val lines = mutableListOf(
        "CFG of ${code.note} at ${hex(code.address)} in ${elf.entryName} (${arch.label}, $size bytes, " +
            "${insns.size} instructions, ${leaderList.size} basic blocks):",
    )
    for ((index, start) in leaderList.withIndex()) {
        val end = leaderList.getOrNull(index + 1) ?: (code.address + size)
        val block = insns.filter { it.address >= start && it.address < end }
        if (block.isEmpty()) continue
        lines += "block ${hex(start)}..${hex(block.last().end)} (${block.size} instruction(s)):"
        for (insn in block) {
            lines += "  ${hex(insn.address)}  ${insn.mnemonic} ${insn.operands}".trimEnd()
        }
        val last = block.last()
        val edges = mutableListOf<String>()
        val targetAddress = branchTarget(last)
        when {
            isReturn(last) -> edges += "return"
            isBranch(last) && targetAddress != null -> {
                edges += "-> ${hex(targetAddress)}" +
                    (elf.symbolAt(targetAddress)?.let { " (${it.name})" } ?: "") +
                    if (targetAddress in byAddress) "" else " (outside this function)"
                val unconditional = last.mnemonic.lowercase() in setOf("b", "jmp")
                if (!unconditional && last.end in byAddress) edges += "fallthrough -> ${hex(last.end)}"
            }
            isBranch(last) -> edges += "indirect branch (target computed at runtime)"
            last.end in byAddress -> edges += "-> ${hex(last.end)}"
            else -> edges += "falls off the end of the known function extent"
        }
        lines += "  edges: ${edges.joinToString(", ")}"
    }
    return lines
}
