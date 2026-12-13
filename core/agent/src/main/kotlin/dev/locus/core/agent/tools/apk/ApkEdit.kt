package dev.locus.core.agent.tools.apk

import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig
import com.android.apksig.ApkVerifier
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.TableBlock
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.Entry
import com.reandroid.arsc.value.ValueType
import com.reandroid.graphics.AndroidColor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.zip.Adler32
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * An edit session over a copy of an APK (docs/design/apk-tools.md, phase 3). Edits accumulate as
 * replacement entry bytes plus ARSCLib documents (binary XML, the resource table) that materialise
 * into replacements at check/build time. The source file is only ever read; [build] writes a new,
 * aligned, signed APK and refuses to overwrite the source.
 *
 * Repacking is done here, not by ARSCLib: entries keep their stored/deflated method, stored
 * entries are aligned (resources.arsc to 4 bytes, native libraries to 16 KiB pages), the old
 * signature files are dropped, patched dex headers get fresh checksums, and apksig signs
 * v1+v2+v3 with the Locus signing key and verifies the result.
 */
class ApkEditSession internal constructor(
    val id: String,
    val displayPath: String,
    private val source: File,
    private val read: ApkSession,
    private val engine: NativeEngine? = null,
) {
    private val replacements = LinkedHashMap<String, ByteArray>()
    private val documents = LinkedHashMap<String, ResXmlDocument>()
    private var module: ApkModule? = null
    private var tableEdited = false
    private var closed = false
    val edits = mutableListOf<String>()

    internal fun checkOpen() {
        if (closed) throw ApkException("APK edit session $id is closed. Start again with apk_edit_open.")
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        runCatching { module?.close() }
        read.close()
    }

    private fun module(): ApkModule {
        checkOpen()
        return module ?: try {
            ApkModule.loadApkFile(source).also { module = it }
        } catch (e: Exception) {
            throw ApkException("Could not parse $displayPath as an APK: ${e.message}")
        }
    }

    /** What can be edited in this APK, shown when the edit session opens. */
    fun summary(): List<String> {
        checkOpen()
        val lines = mutableListOf<String>()
        lines += "Edit session $id over $displayPath (${source.length()} bytes, ${read.entries.size} entries). " +
            "The original file is never changed; apk_build writes a new signed APK."
        val binaryXml = read.entries.count { it.name == ApkSession.MANIFEST || (it.name.startsWith("res/") && it.name.endsWith(".xml")) }
        lines += "Editable: AndroidManifest.xml and $binaryXml binary XML entr${if (binaryXml == 1) "y" else "ies"} " +
            "(apk_edit_text find/replace in string attributes and text, reference retargeting), " +
            if (read.entries.any { it.name == ApkSession.RESOURCES }) {
                "resources.arsc values (apk_edit_resource), "
            } else {
                "no resources.arsc in this APK, "
            } +
            "plain text entries (apk_edit_text), raw bytes of any entry (apk_patch_bytes), and native " +
            "libraries (apk_native_patch_instructions, apk_native_patch_string)."
        lines += "Read first with apk_open/apk_read_text/apk_resource_read; then apk_edit_check, then apk_build. " +
            "The built APK is signed with the Locus signing key, so it installs beside the original only after " +
            "uninstalling it (different signature), unless the package name is changed."
        if (edits.isNotEmpty()) {
            lines += "Pending edits (${edits.size}):"
            edits.forEach { lines += "  $it" }
        }
        return lines
    }

    private fun currentBytes(name: String, maxBytes: Long): ByteArray =
        replacements[name]?.also {
            if (it.size > maxBytes) throw ApkException("Entry '$name' is now ${it.size} bytes, over the $maxBytes-byte limit for this edit.")
        } ?: read.entryBytes(name, maxBytes)

    /**
     * Find/replace in one entry. Plain text: substring replacement with a line diff. Binary XML:
     * string attribute values and text nodes are edited in the ARSCLib document and re-encoded;
     * a reference attribute whose decoded value is exactly [find] can be retargeted when [replace]
     * is another resolvable @type/name reference.
     */
    @Synchronized
    fun editText(name: String, find: String, replace: String): List<String> {
        checkOpen()
        if (find.isEmpty()) throw ApkException("Give a non-empty 'find' text.")
        if (find == replace) throw ApkException("'find' and 'replace' are the same; nothing would change.")
        val info = read.entry(name)
        if (name == ApkSession.RESOURCES) {
            throw ApkException("resources.arsc is the resource table, not text. Use apk_edit_resource to change a value.")
        }
        val head = currentBytes(name, ApkSession.MAX_TEXT_BYTES)
        return if (ApkSession.isBinaryXml(head)) {
            editBinaryXml(name, find, replace)
        } else {
            if (head.take(8192).any { it == 0.toByte() }) {
                throw ApkException("Entry '$name' (${info.size} bytes) is binary, not text. Use apk_patch_bytes for raw bytes.")
            }
            val text = String(head, Charsets.UTF_8)
            val count = text.split(find).size - 1
            if (count == 0) throw ApkException("'$find' does not occur in '$name'. Read it with apk_read_text first.")
            val edited = text.replace(find, replace)
            replacements[name] = edited.toByteArray(Charsets.UTF_8)
            val lines = mutableListOf("Edited $name: $count occurrence(s) of \"$find\" replaced.")
            val before = text.lines()
            val after = edited.lines()
            var shown = 0
            for (i in before.indices) {
                if (before[i] != after.getOrNull(i) && shown < MAX_DIFF_LINES) {
                    lines += "  - ${before[i].trim().take(200)}"
                    lines += "  + ${after[i].trim().take(200)}"
                    shown++
                }
            }
            if (shown == MAX_DIFF_LINES) lines += "  … more changed lines not shown."
            edits += "apk_edit_text $name: \"$find\" -> \"$replace\" ($count)"
            lines
        }
    }

    private fun document(name: String): ResXmlDocument = documents.getOrPut(name) {
        try {
            if (name == ApkSession.MANIFEST) module().androidManifest else module().loadResXmlDocument(name)
        } catch (e: Exception) {
            throw ApkException("Entry '$name' looks like binary XML but could not be decoded: ${e.message}")
        }
    }

    private fun editBinaryXml(name: String, find: String, replace: String): List<String> {
        // The table must be loaded or attribute references cannot decode.
        runCatching { module().tableBlock }
        val doc = document(name)
        val changes = mutableListOf<String>()
        val attributes = doc.recursiveAttributes()
        while (attributes.hasNext()) {
            val attr = attributes.next()
            val element = attr.parentElement?.name ?: "?"
            val attrName = runCatching { attr.name }.getOrNull() ?: "?"
            when (attr.valueType) {
                ValueType.STRING -> {
                    val value = attr.valueAsString ?: continue
                    if (!value.contains(find)) continue
                    val edited = value.replace(find, replace)
                    attr.setValueAsString(edited)
                    changes += "  <$element $attrName>: \"$value\" -> \"$edited\""
                }
                ValueType.REFERENCE, ValueType.DYNAMIC_REFERENCE -> {
                    val decoded = runCatching { attr.decodeValue() }.getOrNull() ?: continue
                    if (decoded != find) continue
                    val target = try {
                        read.resolveResource(replace)
                    } catch (e: ApkException) {
                        throw ApkException(
                            "Attribute <$element $attrName> is the reference $decoded; retargeting needs 'replace' " +
                                "to be a resolvable reference such as @string/app_name. ${e.message}",
                        )
                    }
                    attr.data = target.resourceId
                    changes += "  <$element $attrName>: $decoded -> @${target.type}/${target.name}"
                }
                else -> Unit
            }
        }
        val texts = doc.recursive(com.reandroid.arsc.chunk.xml.ResXmlTextNode::class.java)
        while (texts.hasNext()) {
            val node = texts.next()
            val text = node.text ?: continue
            if (!text.contains(find)) continue
            val edited = text.replace(find, replace)
            node.text = edited
            changes += "  text: \"${text.trim().take(120)}\" -> \"${edited.trim().take(120)}\""
        }
        if (changes.isEmpty()) {
            throw ApkException(
                "\"$find\" was not found in a string attribute, text node or exact reference in '$name'. " +
                    "Decoded values are what apk_read_text shows; a label that points at @string/app_name is " +
                    "changed with apk_edit_resource, not here.",
            )
        }
        edits += "apk_edit_text $name: \"$find\" -> \"$replace\" (${changes.size} attribute/text change(s))"
        return listOf("Edited $name (binary XML, re-encoded at build): ${changes.size} change(s).") + changes.take(MAX_DIFF_LINES) +
            if (changes.size > MAX_DIFF_LINES) listOf("  … ${changes.size - MAX_DIFF_LINES} more change(s) not shown.") else emptyList()
    }

    /**
     * Changes one resource's value. [config] narrows to configurations whose name contains it
     * (such as "en" or "night"); omitted means every defined configuration. Supported value kinds
     * follow the entry's existing type: string, boolean, integer, float, colour and reference.
     */
    @Synchronized
    fun editResource(reference: String, value: String, config: String?): List<String> {
        checkOpen()
        val resource = read.resolveResource(reference)
        val table = module().tableBlock
            ?: throw ApkException("$displayPath has no resources.arsc, so it has no resource table to edit.")
        // Edit through this session's own module/table, resolved by id so it is the same resource.
        val own = table.getResource(resource.resourceId)
            ?: throw ApkException("Resource $reference could not be found in the edit session's table.")
        val lines = mutableListOf<String>()
        var changed = 0
        val configs = own.iterator()
        while (configs.hasNext()) {
            val entry = configs.next()
            if (!entry.isDefined) continue
            val configName = read.configName(entry)
            if (!config.isNullOrBlank() && !configName.contains(config, ignoreCase = true)) continue
            if (entry.isComplex) {
                throw ApkException(
                    "@${own.type}/${own.name} is a complex value (style/array/plurals/attr) in [$configName]; " +
                        "apk_edit_resource changes simple values only. Read it with apk_resource_read.",
                )
            }
            val before = describe(entry)
            setResourceValue(entry, value, reference)
            lines += "  [$configName] $before -> ${describe(entry)}"
            changed++
        }
        if (changed == 0) {
            throw ApkException(
                "No defined configuration of @${own.type}/${own.name} matched" +
                    (config?.let { " config '$it'" } ?: "") + ". apk_resource_read lists the configurations.",
            )
        }
        tableEdited = true
        edits += "apk_edit_resource @${own.type}/${own.name} = \"$value\" ($changed configuration(s))"
        return listOf("Edited @${own.type}/${own.name} (${ApkSession.hexId(own.resourceId)}), $changed configuration(s):") + lines
    }

    private fun describe(entry: Entry): String {
        val type = runCatching { entry.valueType?.name?.lowercase() }.getOrNull()
        val decoded = runCatching { entry.resValue?.decodeValue() }.getOrNull()
        val value = decoded ?: entry.valueAsString ?: "(no value)"
        return if (type != null) "$type: $value" else value
    }

    private fun setResourceValue(entry: Entry, value: String, reference: String) {
        when (entry.valueType) {
            ValueType.STRING -> entry.setValueAsString(value)
            ValueType.BOOLEAN -> entry.setValueAsBoolean(
                value.toBooleanStrictOrNull()
                    ?: throw ApkException("'$value' is not a boolean. Use true or false for $reference."),
            )
            ValueType.DEC, ValueType.HEX -> {
                val parsed = if (value.startsWith("0x", ignoreCase = true)) {
                    value.substring(2).toIntOrNull(16)
                } else {
                    value.toIntOrNull()
                } ?: throw ApkException("'$value' is not an integer for $reference.")
                entry.setValueAsRaw(entry.valueType, parsed)
            }
            ValueType.FLOAT -> {
                val parsed = value.toFloatOrNull()
                    ?: throw ApkException("'$value' is not a float for $reference.")
                entry.setValueAsRaw(ValueType.FLOAT, parsed.toRawBits())
            }
            ValueType.COLOR_ARGB8, ValueType.COLOR_RGB8, ValueType.COLOR_ARGB4, ValueType.COLOR_RGB4 -> {
                val hex = value.removePrefix("#")
                val argb = when (hex.length) {
                    8 -> hex.toLongOrNull(16)?.toInt()
                    6 -> hex.toIntOrNull(16)?.let { (0xFF shl 24) or it }
                    else -> null
                } ?: throw ApkException("'$value' is not a colour. Use #RRGGBB or #AARRGGBB for $reference.")
                entry.setValueAsColor(
                    AndroidColor(
                        (argb ushr 24) and 0xFF, (argb ushr 16) and 0xFF,
                        (argb ushr 8) and 0xFF, argb and 0xFF,
                    ),
                )
            }
            ValueType.REFERENCE, ValueType.DYNAMIC_REFERENCE -> {
                val target = read.resolveResource(value)
                entry.setValueAsReference(target.resourceId)
            }
            else -> throw ApkException(
                "$reference has value type ${entry.valueType}, which apk_edit_resource does not change. " +
                    "Supported: string, boolean, integer, float, colour, reference.",
            )
        }
    }

    /**
     * Patches raw bytes of one entry at [offset]. [expectedHex], when given, must match the bytes
     * currently there (after earlier edits), so a patch written against another build fails loudly
     * instead of corrupting the entry.
     */
    @Synchronized
    fun patchBytes(name: String, offset: Long, hex: String, expectedHex: String?): List<String> {
        checkOpen()
        val patch = parseHex(hex, "hex")
        if (patch.isEmpty()) throw ApkException("Give at least one byte to patch, as hex such as \"1f2003d5\".")
        if (patch.size > MAX_PATCH_BYTES) {
            throw ApkException("A patch is at most $MAX_PATCH_BYTES bytes, not ${patch.size}. Split it into several calls.")
        }
        val info = read.entry(name)
        if (offset < 0 || offset + patch.size > info.size) {
            throw ApkException(
                "Patch at offset $offset with ${patch.size} byte(s) does not fit '$name' (${info.size} bytes). " +
                    "Patches replace bytes; they do not grow the entry.",
            )
        }
        val bytes = currentBytes(name, ApkSession.MAX_ENTRY_BYTES).copyOf()
        val at = offset.toInt()
        val before = bytes.copyOfRange(at, at + patch.size)
        if (!expectedHex.isNullOrBlank()) {
            val expected = parseHex(expectedHex, "expected_hex")
            if (!expected.contentEquals(before)) {
                throw ApkException(
                    "Bytes at $name offset $offset are ${before.toHex()}, not the expected ${expected.toHex()}. " +
                        "Nothing was patched; re-read the entry with apk_read_bytes.",
                )
            }
        }
        patch.copyInto(bytes, at)
        replacements[name] = bytes
        edits += "apk_patch_bytes $name @$offset: ${before.toHex()} -> ${patch.toHex()}"
        return listOf(
            "Patched $name at offset $offset: ${before.toHex()} -> ${patch.toHex()} (${patch.size} byte(s)).",
            "Pending edits: ${edits.size}. apk_edit_check validates, apk_build writes the new APK.",
        )
    }

    /** The ELF of a native entry as currently edited, for the native patch tools. */
    private fun elfOf(name: String): ElfFile =
        ElfFile(name, currentBytes(name, MAX_NATIVE_ENTRY_BYTES))

    /**
     * Assembles [assembly] with Keystone and patches it into a native library at [address]
     * (a virtual address, or a symbol name) or [offset] (a file offset). The assembled bytes
     * replace exactly their own length, or [length] bytes padded with NOPs when longer;
     * [expectedHex] guards the bytes currently there. ARM32 mode follows the symbol/address
     * rules of the read tools and is never guessed.
     */
    @Synchronized
    fun patchInstructions(
        name: String,
        address: String?,
        offset: String?,
        assembly: String,
        modeArg: String?,
        length: Int?,
        expectedHex: String?,
    ): List<String> {
        checkOpen()
        if (assembly.isBlank()) throw ApkException("Give the assembly to patch in, such as \"mov w0, #1; ret\".")
        if ((address == null) == (offset == null)) {
            throw ApkException("Give exactly one of 'address' (virtual address or symbol) or 'offset' (file offset).")
        }
        read.entry(name)
        val elf = elfOf(name)
        val arch = elf.arch ?: throw ApkException(
            "'$name' is machine ${elf.machine}, which the native tools do not assemble for (ARM64, ARM32 and x86_64 only).",
        )
        val va: Long
        val mode: NativeMode
        val note: String
        if (address != null) {
            val code = elf.codeTarget(address, modeArg)
            va = code.address
            mode = code.mode
            note = code.note
        } else {
            val fileOffset = parseNumber(offset!!, "offset")
            va = elf.offsetToVa(fileOffset)
                ?: throw ApkException(
                    "Offset ${hex(fileOffset)} in '$name' is not mapped at runtime, so no address can be " +
                        "given to the assembler. Patch by 'address' instead, or use apk_patch_bytes for unmapped bytes.",
                )
            val code = elf.codeTarget(hex(va), modeArg)
            mode = code.mode
            note = code.note
        }
        val fileOffset = elf.vaToOffset(va)
            ?: throw ApkException("${hex(va)} is not mapped in '$name'. apk_native_map_address shows the mapped ranges.")
        val assembled = try {
            requireEngine(engine).assemble(arch, mode, assembly, va)
        } catch (e: IllegalArgumentException) {
            throw ApkException("Keystone could not assemble \"$assembly\" for ${arch.label} at ${hex(va)}: ${e.message}")
        }
        if (assembled.isEmpty()) throw ApkException("Keystone assembled \"$assembly\" to no bytes; nothing was patched.")
        val patchLength = length ?: assembled.size
        if (patchLength < assembled.size) {
            throw ApkException(
                "\"$assembly\" assembles to ${assembled.size} byte(s), which does not fit the $patchLength-byte " +
                    "slot at ${hex(va)}. Shorten the assembly or give a larger length; nothing was patched.",
            )
        }
        if (patchLength > MAX_PATCH_BYTES) {
            throw ApkException("A patch is at most $MAX_PATCH_BYTES bytes, not $patchLength. Split it into several calls.")
        }
        val nop = when (arch) {
            NativeArch.ARM64 -> byteArrayOf(0x1f, 0x20, 0x03, 0xd5.toByte())
            NativeArch.ARM32 -> if (mode == NativeMode.THUMB) byteArrayOf(0x00, 0xbf.toByte())
                else byteArrayOf(0x00, 0x00, 0xa0.toByte(), 0xe1.toByte())
            NativeArch.X86_64 -> byteArrayOf(0x90.toByte())
        }
        if ((patchLength - assembled.size) % nop.size != 0) {
            throw ApkException(
                "Padding ${assembled.size} assembled byte(s) to $patchLength needs whole ${nop.size}-byte NOPs; " +
                    "choose a length that differs by a multiple of ${nop.size}. Nothing was patched.",
            )
        }
        val patch = assembled + ByteArray(patchLength - assembled.size) { nop[it % nop.size] }
        val bytes = currentBytes(name, MAX_NATIVE_ENTRY_BYTES).copyOf()
        val at = fileOffset.toInt()
        if (at < 0 || at + patch.size > bytes.size) {
            throw ApkException(
                "Patch at ${hex(va)} (offset $fileOffset) with ${patch.size} byte(s) does not fit '$name' " +
                    "(${bytes.size} bytes). Patches replace bytes; they do not grow the entry.",
            )
        }
        val before = bytes.copyOfRange(at, at + patch.size)
        if (!expectedHex.isNullOrBlank()) {
            val expected = parseHex(expectedHex, "expected_hex")
            if (!expected.contentEquals(before)) {
                throw ApkException(
                    "Bytes at $name ${hex(va)} are ${before.hexBytes()}, not the expected ${expected.hexBytes()}. " +
                        "Nothing was patched; disassemble the spot with apk_native_disassemble first.",
                )
            }
        }
        patch.copyInto(bytes, at)
        replacements[name] = bytes
        edits += "apk_native_patch_instructions $name @${hex(va)}: \"$assembly\" -> ${patch.hexBytes()}"
        return listOf(
            "Patched $name at ${hex(va)} (offset $fileOffset, $note): \"$assembly\" assembled to " +
                "${assembled.hexBytes()}" +
                if (patch.size > assembled.size) ", padded with ${patch.size - assembled.size} NOP byte(s) to ${patch.size}" else "" +
                ". Was ${before.hexBytes()}.",
            "Pending edits: ${edits.size}. apk_edit_check validates, apk_build writes the new APK.",
        )
    }

    /**
     * Patches a string in a native library in place. The replacement must fit the original
     * string's slot (its bytes plus the NUL terminator); the rest of the slot is NUL-padded, so
     * no other offset in the library moves. A longer replacement is refused, never overflowed.
     */
    @Synchronized
    fun patchString(
        name: String,
        find: String?,
        address: String?,
        replace: String,
        occurrence: Int?,
    ): List<String> {
        checkOpen()
        if ((find == null) == (address == null)) {
            throw ApkException("Give exactly one of 'find' (the exact current string) or 'address' (where the string starts).")
        }
        read.entry(name)
        val elf = elfOf(name)
        val bytes = currentBytes(name, MAX_NATIVE_ENTRY_BYTES).copyOf()
        val slotStart: Int
        val slotLength: Int
        val current: String
        if (find != null) {
            if (find.isEmpty()) throw ApkException("Give a non-empty 'find' string.")
            val needle = find.toByteArray(Charsets.UTF_8) + 0
            val hits = mutableListOf<Int>()
            var from = 0
            while (true) {
                val at = indexOfBytes(bytes, needle, from)
                if (at < 0) break
                hits += at
                from = at + 1
            }
            if (hits.isEmpty()) {
                throw ApkException(
                    "No NUL-terminated string \"$find\" in '$name'. apk_native_read_items kind=strings lists what is there.",
                )
            }
            val chosen = when {
                occurrence != null -> hits.getOrNull(occurrence - 1)
                    ?: throw ApkException("Occurrence $occurrence does not exist; \"$find\" occurs ${hits.size} time(s) in '$name'.")
                hits.size == 1 -> hits[0]
                else -> throw ApkException(
                    "\"$find\" occurs ${hits.size} times in '$name' (offsets " +
                        hits.take(20).joinToString { hex(it.toLong()) } +
                        "). Give 'occurrence' (1-based) or patch by 'address'; nothing was patched.",
                )
            }
            slotStart = chosen
            slotLength = needle.size
            current = find
        } else {
            val va = parseNumber(address!!, "address")
            val fileOffset = elf.vaToOffset(va)
                ?: throw ApkException("${hex(va)} is not mapped in '$name'. apk_native_map_address shows the mapped ranges.")
            var end = fileOffset.toInt()
            while (end < bytes.size && bytes[end] != 0.toByte()) end++
            if (end >= bytes.size) {
                throw ApkException("No NUL terminator after ${hex(va)} in '$name'; that does not look like a C string slot.")
            }
            slotStart = fileOffset.toInt()
            slotLength = end - slotStart + 1
            current = String(bytes, slotStart, slotLength - 1, Charsets.UTF_8)
        }
        val replacement = replace.toByteArray(Charsets.UTF_8) + 0
        if (replacement.size > slotLength) {
            throw ApkException(
                "\"$replace\" needs ${replacement.size} byte(s) with its terminator, but the slot holding " +
                    "\"$current\" is $slotLength byte(s). A longer string cannot be patched in place without " +
                    "moving every later offset; shorten the replacement. Nothing was patched.",
            )
        }
        replacement.copyInto(bytes, slotStart)
        for (i in slotStart + replacement.size until slotStart + slotLength) bytes[i] = 0
        replacements[name] = bytes
        val va = elf.offsetToVa(slotStart.toLong())
        edits += "apk_native_patch_string $name @${va?.let { hex(it) } ?: hex(slotStart.toLong())}: \"$current\" -> \"$replace\""
        return listOf(
            "Patched string in $name at offset ${hex(slotStart.toLong())}" +
                (va?.let { " (${hex(it)})" } ?: "") +
                ": \"$current\" -> \"$replace\" (${replacement.size} of $slotLength slot byte(s) used, rest NUL-padded).",
            "Pending edits: ${edits.size}. apk_edit_check validates, apk_build writes the new APK.",
        )
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty() || from > haystack.size - needle.size) return -1
        outer@ for (i in from..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    /** Materialises document/table edits into replacement bytes; returns every replacement. */
    @Synchronized
    internal fun materialise(): Map<String, ByteArray> {
        checkOpen()
        for ((name, doc) in documents) {
            if (name == ApkSession.MANIFEST) runCatching { module().refreshManifest() }
            replacements[name] = try {
                doc.bytes
            } catch (e: Exception) {
                throw ApkException("Edited binary XML '$name' could not be re-encoded: ${e.message}")
            }
        }
        if (tableEdited) {
            val table = module().tableBlock
                ?: throw ApkException("$displayPath has no resources.arsc to write back.")
            runCatching { module().refreshTable() }
            replacements[ApkSession.RESOURCES] = try {
                table.bytes
            } catch (e: Exception) {
                throw ApkException("Edited resources.arsc could not be re-encoded: ${e.message}")
            }
        }
        // A patched dex needs fresh header checksums or Android refuses to load it.
        for ((name, bytes) in replacements) {
            if (ApkSession.DEX_NAME.matches(name)) fixDexHeader(bytes)
        }
        return LinkedHashMap(replacements)
    }

    /** Validates pending edits by re-parsing what would be written. Returns problem lines. */
    @Synchronized
    fun check(): List<String> {
        checkOpen()
        val problems = mutableListOf<String>()
        val notes = mutableListOf<String>()
        if (edits.isEmpty()) notes += "No pending edits yet; apk_build would repackage the APK unchanged (new signature)."
        val materialised = try {
            materialise()
        } catch (e: ApkException) {
            return listOf("Edit check FAILED for $displayPath:", "  ${e.message}")
        }
        for ((name, bytes) in materialised) {
            when {
                name == ApkSession.MANIFEST || (name.startsWith("res/") && name.endsWith(".xml") && isBinaryXmlEntry(name)) -> {
                    try {
                        val doc = ResXmlDocument()
                        doc.readBytes(ByteArrayInputStream(bytes))
                        val root = doc.documentElement?.name
                        if (root.isNullOrEmpty()) problems += "$name re-parses but has no root element."
                        else notes += "$name re-parses as binary XML (root <$root>, ${bytes.size} bytes)."
                        if (name == ApkSession.MANIFEST && root != "manifest") {
                            problems += "AndroidManifest.xml root is <$root>, not <manifest>."
                        }
                    } catch (e: Exception) {
                        problems += "$name does not re-parse as binary XML: ${e.message}"
                    }
                }
                name == ApkSession.RESOURCES -> {
                    try {
                        val table = TableBlock()
                        table.readBytes(ByteArrayInputStream(bytes))
                        val packages = table.listPackages().count()
                        notes += "resources.arsc re-parses (${bytes.size} bytes, $packages package(s))."
                    } catch (e: Exception) {
                        problems += "resources.arsc does not re-parse: ${e.message}"
                    }
                }
                ApkSession.DEX_NAME.matches(name) -> {
                    try {
                        val dex = DexBackedDexFile(Opcodes.getDefault(), bytes)
                        notes += "$name re-parses as dex (${dex.classes.size} classes, header checksums refreshed)."
                    } catch (e: Exception) {
                        problems += "$name does not re-parse as dex: ${e.message}"
                    }
                }
                name.endsWith(".so") && bytes.size >= 64 && bytes[0] == 0x7f.toByte() -> {
                    try {
                        val elf = ElfFile(name, bytes)
                        notes += "$name re-parses as ELF (${elf.arch?.label ?: "machine ${elf.machine}"}, ${bytes.size} bytes)."
                    } catch (e: ApkException) {
                        problems += "$name no longer parses as ELF: ${e.message}"
                    }
                }
                else -> notes += "$name replaced (${bytes.size} bytes)."
            }
        }
        val dropped = read.entries.count { isSignatureFile(it.name) }
        if (dropped > 0) notes += "$dropped old signature file(s) will be dropped and the APK re-signed with the Locus key."
        val storedNative = read.entries.count { it.stored && it.name.startsWith("lib/") && it.name.endsWith(".so") }
        if (storedNative > 0) notes += "$storedNative stored native librar${if (storedNative == 1) "y" else "ies"} will be page-aligned (16 KiB)."
        return if (problems.isEmpty()) {
            listOf("Edit check OK for $displayPath (${edits.size} pending edit(s)):") + notes.map { "  $it" }
        } else {
            listOf("Edit check FAILED for $displayPath (${problems.size} problem(s)):") +
                problems.map { "  PROBLEM: $it" } + notes.map { "  $it" }
        }
    }

    private fun isBinaryXmlEntry(name: String): Boolean =
        runCatching { ApkSession.isBinaryXml(read.entryBytes(name, 4096)) }.getOrDefault(false)

    /**
     * Repacks, aligns and signs to [output] (already resolved inside the workspace by the caller),
     * then verifies the signature and re-opens the result. The source is never overwritten.
     */
    @Synchronized
    fun build(output: File, outputDisplay: String, signingKeyDir: File): List<String> {
        checkOpen()
        if (output.canonicalFile == source.canonicalFile) {
            throw ApkException("Output '$outputDisplay' is the source APK. The original is never overwritten; choose another name.")
        }
        if (output.exists()) {
            throw ApkException("'$outputDisplay' already exists. Choose another output name so nothing is overwritten.")
        }
        val problems = check().filter { it.contains("PROBLEM:") || it.startsWith("Edit check FAILED") }
        if (problems.isNotEmpty()) {
            throw ApkException("apk_edit_check failed, so nothing was built:\n" + problems.joinToString("\n"))
        }
        val materialised = materialise()
        output.parentFile?.mkdirs()
        val unsigned = File(output.parentFile, ".${output.name}.unsigned")
        try {
            writeUnsignedApk(unsigned, materialised)
            val key = ApkSigningKey.loadOrCreate(signingKeyDir)
            val minSdk = runCatching { module().androidManifest.minSdkVersion }.getOrNull() ?: 21
            val signerConfig = ApkSigner.SignerConfig.Builder("locus", KeyConfig.Jca(key.privateKey), listOf(key.certificate)).build()
            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsigned)
                .setOutputApk(output)
                .setMinSdkVersion(minSdk)
                .setV1SigningEnabled(minSdk < 24)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setAlignmentPreserved(true)
                .setLibraryPageAlignmentBytes(16 * 1024)
                .build()
                .sign()
        } catch (e: ApkException) {
            output.delete()
            throw e
        } catch (e: Exception) {
            output.delete()
            throw ApkException("Building '$outputDisplay' failed: ${e.message}")
        } finally {
            unsigned.delete()
        }
        val verify = try {
            ApkVerifier.Builder(output)
                .setMinCheckedPlatformVersion(runCatching { module().androidManifest.minSdkVersion }.getOrNull() ?: 21)
                .setMaxCheckedPlatformVersion(10000)
                .build().verify()
        } catch (e: Exception) {
            throw ApkException("Built '$outputDisplay' but signature verification could not run: ${e.message}")
        }
        if (!verify.isVerified) {
            val errors = verify.allErrors.joinToString("; ") { it.toString() }
            output.delete()
            throw ApkException("Built APK did not verify, so it was deleted. Errors: $errors")
        }
        val schemes = listOfNotNull(
            if (verify.isVerifiedUsingV1Scheme) "v1" else null,
            if (verify.isVerifiedUsingV2Scheme) "v2" else null,
            if (verify.isVerifiedUsingV3Scheme) "v3" else null,
        ).joinToString("+")
        val cert = verify.signerCertificates.firstOrNull()
        val fingerprint = cert?.let {
            MessageDigest.getInstance("SHA-256").digest(it.encoded).joinToString(":") { b -> "%02X".format(b) }
        }
        val lines = mutableListOf<String>()
        lines += "Built $outputDisplay (${output.length()} bytes) from $displayPath with ${edits.size} edit(s); " +
            "signature $schemes verified by apksig."
        if (fingerprint != null) lines += "Signing certificate SHA-256: $fingerprint (Locus signing key; different from the original, " +
            "so uninstall the original before installing this, or change the package name)."
        if (edits.isNotEmpty()) {
            lines += "Edits applied:"
            edits.forEach { lines += "  $it" }
        }
        // Re-open the result with the phase 1 reader as a final sanity check.
        val reopened = ApkSession("verify", outputDisplay, output)
        try {
            lines += "Re-opened output:"
            lines += reopened.summary().dropLast(1).map { "  $it" }
        } finally {
            reopened.close()
        }
        return lines
    }

    /** Writes the repacked (unsigned) APK: same entries/methods, aligned, signature files dropped. */
    private fun writeUnsignedApk(target: File, materialised: Map<String, ByteArray>) {
        ZipFile(source).use { zip ->
            target.outputStream().buffered().use { out ->
                val writer = AlignedZipWriter(out)
                for (info in read.entries) {
                    if (isSignatureFile(info.name)) continue
                    val replacement = materialised[info.name]
                    val zipEntry = zip.getEntry(info.name)
                    val time = zipEntry?.time ?: 0L
                    if (replacement != null) {
                        writer.write(info.name, replacement, info.stored, time)
                    } else {
                        val entry = zipEntry ?: throw ApkException("Entry '${info.name}' vanished from $displayPath.")
                        zip.getInputStream(entry).use { input ->
                            writer.write(info.name, input.readBytes(), info.stored, time)
                        }
                    }
                }
                writer.finish()
            }
        }
    }

    companion object {
        private const val MAX_DIFF_LINES = 40
        private const val MAX_PATCH_BYTES = 8192
        private const val MAX_NATIVE_ENTRY_BYTES = 128L * 1024 * 1024

        /** Old JAR/APK signature files; the signing block is not an entry and is dropped by repacking. */
        fun isSignatureFile(name: String): Boolean {
            if (!name.startsWith("META-INF/")) return false
            val base = name.removePrefix("META-INF/")
            if (base.contains('/')) return false
            val upper = base.uppercase()
            return upper == "MANIFEST.MF" || upper.endsWith(".SF") || upper.endsWith(".RSA") ||
                upper.endsWith(".DSA") || upper.endsWith(".EC")
        }

        fun parseHex(text: String, what: String): ByteArray {
            val clean = text.replace(" ", "").replace("0x", "", ignoreCase = true).trim()
            if (clean.length % 2 != 0 || clean.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
                throw ApkException("'$what' must be even-length hex such as \"1f2003d5\", not \"$text\".")
            }
            return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        /** Refreshes a dex header's SHA-1 signature and Adler-32 checksum after patching. */
        fun fixDexHeader(bytes: ByteArray) {
            if (bytes.size < 112) return
            val sha1 = MessageDigest.getInstance("SHA-1").digest(bytes.copyOfRange(32, bytes.size))
            sha1.copyInto(bytes, 12)
            val adler = Adler32()
            adler.update(bytes, 12, bytes.size - 12)
            val value = adler.value.toInt()
            for (i in 0..3) bytes[8 + i] = (value ushr (8 * i)).toByte()
        }
    }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/**
 * A minimal zip writer that keeps stored entries aligned: resources.arsc to 4 bytes and native
 * libraries to 16 KiB pages, using the Android alignment extra field (0xd935) as zipalign does.
 * Deflated entries need no alignment. Entry order and timestamps are preserved by the caller.
 */
internal class AlignedZipWriter(private val out: OutputStream) {
    private data class Central(
        val name: ByteArray, val method: Int, val crc: Long, val compressed: Long,
        val size: Long, val offset: Long, val time: Long,
    )

    private val centrals = mutableListOf<Central>()
    private var written = 0L

    fun write(name: String, data: ByteArray, stored: Boolean, time: Long) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val crc = CRC32().apply { update(data) }.value
        val method = if (stored) ZipEntry.STORED else ZipEntry.DEFLATED
        val payload = if (stored) data else deflate(data)
        val alignment = when {
            !stored -> 1
            name == ApkSession.RESOURCES -> 4
            name.startsWith("lib/") && name.endsWith(".so") -> 16 * 1024
            else -> 4
        }
        val headerSize = 30 + nameBytes.size
        var extraSize = 0
        if (alignment > 1) {
            val dataOffset = written + headerSize
            val padding = ((alignment - (dataOffset % alignment)) % alignment).toInt()
            // Extra field needs at least its 4-byte header; pad a whole alignment period if short.
            extraSize = if (padding == 0) 0 else if (padding < 4) padding + alignment else padding
        }
        val offset = written
        writeInt(0x04034b50)
        writeShort(20) // version needed
        writeShort(0x0800) // UTF-8 names
        writeShort(method)
        val (dosTime, dosDate) = dosDateTime(time)
        writeShort(dosTime)
        writeShort(dosDate)
        writeInt(crc.toInt())
        writeInt(payload.size)
        writeInt(data.size)
        writeShort(nameBytes.size)
        writeShort(extraSize)
        writeBytes(nameBytes)
        if (extraSize > 0) {
            writeShort(0xd935)
            writeShort(extraSize - 4)
            writeBytes(ByteArray(extraSize - 4))
        }
        writeBytes(payload)
        centrals += Central(nameBytes, method, crc, payload.size.toLong(), data.size.toLong(), offset, time)
    }

    fun finish() {
        val centralStart = written
        for (c in centrals) {
            writeInt(0x02014b50)
            writeShort(20) // version made by
            writeShort(20) // version needed
            writeShort(0x0800)
            writeShort(c.method)
            val (dosTime, dosDate) = dosDateTime(c.time)
            writeShort(dosTime)
            writeShort(dosDate)
            writeInt(c.crc.toInt())
            writeInt(c.compressed.toInt())
            writeInt(c.size.toInt())
            writeShort(c.name.size)
            writeShort(0) // extra
            writeShort(0) // comment
            writeShort(0) // disk
            writeShort(0) // internal attrs
            writeInt(0) // external attrs
            writeInt(c.offset.toInt())
            writeBytes(c.name)
        }
        val centralSize = written - centralStart
        writeInt(0x06054b50)
        writeShort(0)
        writeShort(0)
        writeShort(centrals.size)
        writeShort(centrals.size)
        writeInt(centralSize.toInt())
        writeInt(centralStart.toInt())
        writeShort(0)
        out.flush()
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(data)
        deflater.finish()
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(chunk)
            if (n > 0) buffer.write(chunk, 0, n)
        }
        deflater.end()
        return buffer.toByteArray()
    }

    private fun dosDateTime(time: Long): Pair<Int, Int> {
        if (time <= 0) return 0 to 0x21 // 1980-01-01
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = time
        val year = cal.get(java.util.Calendar.YEAR).coerceIn(1980, 2107)
        val dosTime = (cal.get(java.util.Calendar.HOUR_OF_DAY) shl 11) or
            (cal.get(java.util.Calendar.MINUTE) shl 5) or (cal.get(java.util.Calendar.SECOND) / 2)
        val dosDate = ((year - 1980) shl 9) or ((cal.get(java.util.Calendar.MONTH) + 1) shl 5) or
            cal.get(java.util.Calendar.DAY_OF_MONTH)
        return dosTime to dosDate
    }

    private fun writeBytes(bytes: ByteArray) {
        out.write(bytes)
        written += bytes.size
    }

    private fun writeShort(value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        written += 2
    }

    private fun writeInt(value: Int) {
        for (i in 0..3) out.write((value ushr (8 * i)) and 0xFF)
        written += 4
    }
}

/**
 * The Locus APK signing key: one RSA-2048 keypair with a self-signed certificate, generated on
 * first build and kept in app-private storage beside the workspace (never inside it, so workspace
 * tools and Linux cannot read it). Reusing one key means rebuilt APKs update each other. The
 * certificate is hand-encoded DER because core/agent is a plain JVM module: no Android Keystore
 * APIs, and no extra library for one certificate.
 */
internal class ApkSigningKey(val privateKey: PrivateKey, val certificate: X509Certificate) {
    companion object {
        @Synchronized
        fun loadOrCreate(dir: File): ApkSigningKey {
            val keyFile = File(dir, "signing-key.pkcs8")
            val certFile = File(dir, "signing-cert.der")
            if (keyFile.isFile && certFile.isFile) {
                try {
                    val key = KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                    val cert = CertificateFactory.getInstance("X.509")
                        .generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
                    return ApkSigningKey(key, cert)
                } catch (e: Exception) {
                    throw ApkException("The saved Locus signing key in ${dir.name} could not be read: ${e.message}")
                }
            }
            dir.mkdirs()
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val certDer = selfSignedCertificate(pair)
            keyFile.writeBytes(pair.private.encoded)
            certFile.writeBytes(certDer)
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
            return ApkSigningKey(pair.private, cert)
        }

        /** A minimal X.509 v3 self-signed certificate: CN=Locus APK signing, SHA256withRSA, 20 years. */
        private fun selfSignedCertificate(pair: java.security.KeyPair): ByteArray {
            val signatureAlgorithm = derSequence(derOid(intArrayOf(1, 2, 840, 113549, 1, 1, 11)), derNull())
            val name = derSequence(
                derSet(derSequence(derOid(intArrayOf(2, 5, 4, 3)), derUtf8("Locus APK signing"))),
            )
            val now = System.currentTimeMillis()
            val validity = derSequence(derUtcTime(now - 86_400_000L), derUtcTime(now + 20L * 365 * 86_400_000L))
            val serial = BigInteger.valueOf(now).toByteArray()
            val tbs = derSequence(
                derExplicit(0, derInteger(byteArrayOf(2))),
                derInteger(serial),
                signatureAlgorithm,
                name,
                validity,
                name,
                pair.public.encoded, // SubjectPublicKeyInfo, already DER
            )
            val signer = Signature.getInstance("SHA256withRSA")
            signer.initSign(pair.private)
            signer.update(tbs)
            val signature = signer.sign()
            return derSequence(tbs, signatureAlgorithm, derBitString(signature))
        }

        private fun derLength(length: Int): ByteArray = when {
            length < 128 -> byteArrayOf(length.toByte())
            length < 256 -> byteArrayOf(0x81.toByte(), length.toByte())
            else -> byteArrayOf(0x82.toByte(), (length ushr 8).toByte(), length.toByte())
        }

        private fun der(tag: Int, content: ByteArray): ByteArray =
            byteArrayOf(tag.toByte()) + derLength(content.size) + content

        private fun derSequence(vararg parts: ByteArray): ByteArray =
            der(0x30, parts.fold(ByteArray(0)) { acc, part -> acc + part })

        private fun derSet(part: ByteArray): ByteArray = der(0x31, part)

        private fun derExplicit(number: Int, content: ByteArray): ByteArray = der(0xA0 + number, content)

        private fun derInteger(bytes: ByteArray): ByteArray {
            var value = bytes
            while (value.size > 1 && value[0] == 0.toByte() && (value[1].toInt() and 0x80) == 0) {
                value = value.copyOfRange(1, value.size)
            }
            if ((value[0].toInt() and 0x80) != 0) value = byteArrayOf(0) + value
            return der(0x02, value)
        }

        private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

        private fun derUtf8(text: String): ByteArray = der(0x0C, text.toByteArray(Charsets.UTF_8))

        private fun derBitString(bytes: ByteArray): ByteArray = der(0x03, byteArrayOf(0) + bytes)

        private fun derOid(arcs: IntArray): ByteArray {
            val body = ByteArrayOutputStream()
            body.write(arcs[0] * 40 + arcs[1])
            for (arc in arcs.drop(2)) {
                val stack = mutableListOf<Int>()
                var value = arc
                stack += value and 0x7F
                value = value ushr 7
                while (value > 0) {
                    stack += (value and 0x7F) or 0x80
                    value = value ushr 7
                }
                stack.reversed().forEach { body.write(it) }
            }
            return der(0x06, body.toByteArray())
        }

        private fun derUtcTime(millis: Long): ByteArray {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            cal.timeInMillis = millis
            val text = "%02d%02d%02d%02d%02d%02dZ".format(
                cal.get(java.util.Calendar.YEAR) % 100, cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH), cal.get(java.util.Calendar.HOUR_OF_DAY),
                cal.get(java.util.Calendar.MINUTE), cal.get(java.util.Calendar.SECOND),
            )
            return der(0x17, text.toByteArray(Charsets.US_ASCII))
        }
    }
}
