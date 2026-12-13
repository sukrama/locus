package dev.locus.core.agent

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableIntEncodedValue
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import dev.locus.core.agent.tools.Workspace
import dev.locus.core.agent.tools.apk.NativeArch
import dev.locus.core.agent.tools.apk.NativeEngine
import dev.locus.core.agent.tools.apk.NativeInsn
import dev.locus.core.agent.tools.apk.NativeMode
import dev.locus.core.agent.tools.apk.apkTools
import dev.locus.core.model.ApkTools
import dev.locus.core.model.ToolCapability
import dev.locus.core.model.ToolPolicy
import dev.locus.core.model.ToolRisk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The APK tools (docs/design/apk-tools.md) over a synthetic APK: a zip with a manifest entry, a text
 * asset, a native library and a dex entry. The manifest here is plain text, so ARSCLib cannot parse
 * it and the summary says so; binary-manifest and resource-table reading are exercised against a
 * real APK in the design doc's verification notes. A second APK carries a real dex built with
 * dexlib2's own writer, for the outline and cross-reference tools.
 */
class ApkToolsTest {
    private val base: File = Files.createTempDirectory("locus-apk").toFile()
    private val ws = Workspace(File(base, "workspace"), File(base, "trash"))
    private val tools = apkTools(ws, FakeNativeEngine).associateBy { it.spec.name }

    init {
        writeApk(File(ws.base, "sample.apk"))
        writeNativeApk(File(ws.base, "native.apk"))
        writeDexApk(File(ws.base, "dex.apk"))
        // Enough entries that apk_list pages through apk_continue.
        writeApk(File(ws.base, "many.apk"), extraEntries = 600)
        File(ws.base, "notes.txt").writeText("not an apk")
    }

    @AfterTest
    fun cleanup() {
        base.deleteRecursively()
    }

    private fun writeApk(file: File, extraEntries: Int = 0) {
        ZipOutputStream(file.outputStream()).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
            entry("AndroidManifest.xml", "<manifest package=\"com.example.sample\"/>".toByteArray())
            entry("assets/config.json", "{\"api\":\"https://api.example.com\",\"login\":true}".toByteArray())
            // Stored, like a native library in an extractNativeLibs=false APK, so alignment is testable.
            val so = byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0)
            val soEntry = ZipEntry("lib/arm64-v8a/libsample.so").apply {
                method = ZipEntry.STORED
                size = so.size.toLong()
                compressedSize = so.size.toLong()
                crc = java.util.zip.CRC32().apply { update(so) }.value
            }
            zip.putNextEntry(soEntry); zip.write(so); zip.closeEntry()
            entry("classes.dex", "dex\n038\u0000not-a-real-dex".toByteArray())
            repeat(extraEntries) { entry("assets/file-%04d.txt".format(it), "entry $it".toByteArray()) }
        }
    }

    /** An APK whose classes.dex defines Greeter (calling Helper, using a string and a resource id) and SubGreeter. */
    private fun writeDexApk(file: File) {
        val pub = AccessFlags.PUBLIC.value
        val greet = ImmutableMethod(
            "Lcom/example/Greeter;", "greet", emptyList(), "V", pub, emptySet(), emptySet(),
            ImmutableMethodImplementation(
                2,
                listOf(
                    ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("hello premium")),
                    ImmutableInstruction35c(
                        Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                        ImmutableMethodReference("Lcom/example/Helper;", "help", emptyList(), "V"),
                    ),
                    ImmutableInstruction21c(
                        Opcode.SGET, 0,
                        ImmutableFieldReference("Lcom/example/Greeter;", "APP_NAME_ID", "I"),
                    ),
                    ImmutableInstruction31i(Opcode.CONST, 1, 0x7f0f0114),
                    ImmutableInstruction10x(Opcode.RETURN_VOID),
                ),
                emptyList(), emptyList(),
            ),
        )
        val greeter = ImmutableClassDef(
            "Lcom/example/Greeter;", pub, "Ljava/lang/Object;", emptyList(), "Greeter.kt", emptySet(),
            listOf(
                ImmutableField(
                    "Lcom/example/Greeter;", "APP_NAME_ID", "I",
                    pub or AccessFlags.STATIC.value or AccessFlags.FINAL.value,
                    ImmutableIntEncodedValue(0x7f0f0114), emptySet(), emptySet(),
                ),
            ),
            listOf(greet),
        )
        val helper = ImmutableClassDef(
            "Lcom/example/Helper;", pub, "Ljava/lang/Object;", emptyList(), null, emptySet(),
            emptyList(),
            listOf(
                ImmutableMethod(
                    "Lcom/example/Helper;", "help", emptyList(), "V",
                    pub or AccessFlags.STATIC.value, emptySet(), emptySet(),
                    ImmutableMethodImplementation(
                        1, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), emptyList(), emptyList(),
                    ),
                ),
            ),
        )
        val sub = ImmutableClassDef(
            "Lcom/example/SubGreeter;", pub, "Lcom/example/Greeter;", emptyList(), null, emptySet(),
            emptyList(), emptyList(),
        )
        val store = MemoryDataStore()
        DexPool.writeTo(store, ImmutableDexFile(Opcodes.getDefault(), listOf(greeter, helper, sub)))
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write("<manifest package=\"com.example.dex\"/>".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("classes.dex")); zip.write(store.data); zip.closeEntry()
        }
    }

    private suspend fun run(name: String, vararg args: Pair<String, Any>): ToolResult {
        val json = JsonObject(args.associate { (k, v) -> k to if (v is Int) JsonPrimitive(v) else JsonPrimitive(v.toString()) })
        return try {
            tools.getValue(name).execute(json)
        } catch (e: ToolException) {
            ToolResult.error(e.message.orEmpty())
        }
    }

    @Test
    fun `list available, open, list, search, read, close`() = runTest {
        val available = run(ApkTools.LIST_AVAILABLE)
        assertTrue("sample.apk" in available.content, available.content)
        assertTrue("many.apk" in available.content, available.content)

        val opened = run(ApkTools.OPEN, "path" to "sample.apk")
        assertFalse(opened.isError, opened.content)
        assertTrue("session apk-" in opened.content, opened.content)
        assertTrue("4 entries" in opened.content, opened.content)
        assertTrue("lib/arm64-v8a/libsample.so" !in opened.content, opened.content)
        assertTrue("native libraries: 1 (arm64-v8a)" in opened.content, opened.content)
        assertTrue("classes.dex" in opened.content, opened.content)

        val listed = run(ApkTools.LIST, "prefix" to "lib/")
        assertTrue("lib/arm64-v8a/libsample.so  8" in listed.content, listed.content)

        val byName = run(ApkTools.SEARCH, "query" to "config", "scope" to "names")
        assertTrue("assets/config.json" in byName.content, byName.content)

        val byText = run(ApkTools.SEARCH, "query" to "api.example.com", "scope" to "text")
        assertTrue("assets/config.json:1:" in byText.content, byText.content)

        val dex = run(ApkTools.SEARCH, "query" to "anything", "scope" to "dex")
        assertTrue("could not be parsed as dex" in dex.content, dex.content)

        val text = run(ApkTools.READ_TEXT, "entry" to "assets/config.json")
        assertTrue("api.example.com" in text.content, text.content)

        val binary = run(ApkTools.READ_TEXT, "entry" to "lib/arm64-v8a/libsample.so")
        assertTrue(binary.isError, binary.content)
        assertTrue("apk_read_bytes" in binary.content, binary.content)

        val bytes = run(ApkTools.READ_BYTES, "entry" to "lib/arm64-v8a/libsample.so", "offset" to 0, "length" to 8)
        assertTrue("7f 45 4c 46" in bytes.content, bytes.content)
        assertTrue("|.ELF....|" in bytes.content, bytes.content)

        val noResources = run(ApkTools.RESOURCE_READ, "reference" to "@string/app_name")
        assertTrue(noResources.isError, noResources.content)
        assertTrue("no resources.arsc" in noResources.content, noResources.content)

        val closed = run(ApkTools.CLOSE)
        assertTrue("Closed sample.apk" in closed.content, closed.content)

        val afterClose = run(ApkTools.LIST)
        assertTrue(afterClose.isError, afterClose.content)
        assertTrue("No APK is open" in afterClose.content, afterClose.content)
    }

    @Test
    fun `dex outline, dex xref and resource xref over a real dex`() = runTest {
        run(ApkTools.OPEN, "path" to "dex.apk")

        val outline = run(ApkTools.DEX_OUTLINE_CLASS, "class" to "Greeter")
        assertFalse(outline.isError, outline.content)
        assertTrue("com.example.Greeter  (Lcom/example/Greeter;)" in outline.content, outline.content)
        assertTrue("extends java.lang.Object" in outline.content, outline.content)
        assertTrue("public static final int APP_NAME_ID = 2131689748" in outline.content, outline.content)
        assertTrue("public void greet()  [5 instruction(s)" in outline.content, outline.content)
        assertTrue("direct subclasses in this APK (1): com.example.SubGreeter" in outline.content, outline.content)

        val ambiguous = run(ApkTools.DEX_OUTLINE_CLASS, "class" to "example")
        assertTrue("3 classes match 'example'" in ambiguous.content, ambiguous.content)

        val missing = run(ApkTools.DEX_OUTLINE_CLASS, "class" to "Nope")
        assertTrue(missing.isError && "apk_dex_xref" in missing.content, missing.content)

        val callers = run(ApkTools.DEX_XREF, "target" to "com.example.Helper#help")
        assertTrue("Lcom/example/Greeter;->greet()V  [invoke-static]" in callers.content, callers.content)

        val fieldUse = run(ApkTools.DEX_XREF, "target" to "Lcom/example/Greeter;->APP_NAME_ID:I")
        assertTrue("[sget]" in fieldUse.content, fieldUse.content)

        val stringUse = run(ApkTools.DEX_XREF, "target" to "string:hello premium")
        assertTrue("Lcom/example/Greeter;->greet()V  [const-string]" in stringUse.content, stringUse.content)

        val classUse = run(ApkTools.DEX_XREF, "target" to "com.example.Greeter")
        assertTrue("Lcom/example/SubGreeter;  [superclass]" in classUse.content, classUse.content)

        val badKind = run(ApkTools.DEX_XREF, "target" to "com.example.Greeter", "kind" to "everything")
        assertTrue(badKind.isError && "kind must be one of" in badKind.content, badKind.content)

        // No resources.arsc in the synthetic APK: an explicit error, not a crash.
        val noTable = run(ApkTools.RESOURCE_XREF, "reference" to "@string/app_name")
        assertTrue(noTable.isError && "no resources.arsc" in noTable.content, noTable.content)
    }

    @Test
    fun `long results page through apk_continue`() = runTest {
        run(ApkTools.OPEN, "path" to "many.apk")
        val first = run(ApkTools.LIST)
        assertTrue("apk_continue" in first.content, first.content.takeLast(200))
        val cursor = Regex("cursor \"(page-\\d+)\"").find(first.content)!!.groupValues[1]
        val second = run(ApkTools.CONTINUE, "cursor" to cursor)
        assertFalse(second.isError, second.content)
        assertTrue("assets/file-" in second.content, second.content.take(200))
        // A cursor is single-use.
        val again = run(ApkTools.CONTINUE, "cursor" to cursor)
        assertTrue(again.isError, again.content)
    }

    @Test
    fun `bad input is an explicit error, not a crash`() = runTest {
        val missing = run(ApkTools.OPEN, "path" to "nope.apk")
        assertTrue(missing.isError && "apk_list_available_apks" in missing.content, missing.content)

        val notApk = run(ApkTools.OPEN, "path" to "notes.txt")
        assertTrue(notApk.isError && "not a readable APK" in notApk.content, notApk.content)

        run(ApkTools.OPEN, "path" to "sample.apk")
        val noEntry = run(ApkTools.READ_TEXT, "entry" to "assets/missing.txt")
        assertTrue(noEntry.isError && "apk_list" in noEntry.content, noEntry.content)

        val badScope = run(ApkTools.SEARCH, "query" to "x", "scope" to "everything")
        assertTrue(badScope.isError && "scope must be one of" in badScope.content, badScope.content)

        val pastEnd = run(ApkTools.READ_BYTES, "entry" to "assets/config.json", "offset" to 10_000, "length" to 8)
        assertTrue(pastEnd.isError && "past the end" in pastEnd.content, pastEnd.content)
    }

    @Test
    fun `edit, check and build a signed APK without touching the original`() = runTest {
        val originalBytes = File(ws.base, "sample.apk").readBytes()

        val opened = run(ApkTools.EDIT_OPEN, "path" to "sample.apk")
        assertFalse(opened.isError, opened.content)
        assertTrue("Edit session edit-" in opened.content, opened.content)
        assertTrue("original file is never changed" in opened.content, opened.content)

        val edited = run(
            ApkTools.EDIT_TEXT, "entry" to "assets/config.json",
            "find" to "api.example.com", "replace" to "api.example.org",
        )
        assertFalse(edited.isError, edited.content)
        assertTrue("1 occurrence(s)" in edited.content, edited.content)
        assertTrue("+ {\"api\":\"https://api.example.org\"" in edited.content, edited.content)

        val noFind = run(ApkTools.EDIT_TEXT, "entry" to "assets/config.json", "find" to "nope", "replace" to "x")
        assertTrue(noFind.isError && "does not occur" in noFind.content, noFind.content)

        val patched = run(
            ApkTools.PATCH_BYTES, "entry" to "lib/arm64-v8a/libsample.so",
            "offset" to 4, "hex" to "03", "expected_hex" to "02",
        )
        assertFalse(patched.isError, patched.content)
        assertTrue("02 -> 03" in patched.content, patched.content)

        val guard = run(
            ApkTools.PATCH_BYTES, "entry" to "lib/arm64-v8a/libsample.so",
            "offset" to 4, "hex" to "09", "expected_hex" to "02",
        )
        assertTrue(guard.isError && "not the expected" in guard.content, guard.content)

        val noTable = run(ApkTools.EDIT_RESOURCE, "reference" to "@string/app_name", "value" to "Edited")
        assertTrue(noTable.isError && "no resources.arsc" in noTable.content, noTable.content)

        val check = run(ApkTools.EDIT_CHECK)
        assertFalse(check.isError, check.content)
        assertTrue("Edit check OK" in check.content, check.content)

        val built = run(ApkTools.BUILD)
        assertFalse(built.isError, built.content)
        assertTrue("Built sample-edited.apk" in built.content, built.content)
        assertTrue("verified by apksig" in built.content, built.content)
        assertTrue(File(ws.base, "sample-edited.apk").isFile)
        assertTrue(originalBytes.contentEquals(File(ws.base, "sample.apk").readBytes()))

        // The stored native library is page-aligned in the built APK.
        val out = File(ws.base, "sample-edited.apk").readBytes()
        assertEquals(0L, storedDataOffset(out, "lib/arm64-v8a/libsample.so") % (16 * 1024))

        // Building over the source or an existing output is refused.
        val overSource = run(ApkTools.BUILD, "output" to "sample.apk")
        assertTrue(overSource.isError && "never overwritten" in overSource.content, overSource.content)
        val overOutput = run(ApkTools.BUILD)
        assertTrue(overOutput.isError && "already exists" in overOutput.content, overOutput.content)

        // The edits are in the built APK, readable through the phase 1 tools.
        run(ApkTools.OPEN, "path" to "sample-edited.apk")
        val config = run(ApkTools.READ_TEXT, "entry" to "assets/config.json")
        assertTrue("api.example.org" in config.content, config.content)
        val soBytes = run(ApkTools.READ_BYTES, "entry" to "lib/arm64-v8a/libsample.so", "offset" to 0, "length" to 8)
        assertTrue("7f 45 4c 46 03" in soBytes.content, soBytes.content)
    }

    /** Data offset of a stored entry, walking local file headers. */
    private fun storedDataOffset(apk: ByteArray, name: String): Long {
        var pos = 0
        while (pos + 30 <= apk.size) {
            if (!(apk[pos] == 0x50.toByte() && apk[pos + 1] == 0x4b.toByte() &&
                    apk[pos + 2] == 0x03.toByte() && apk[pos + 3] == 0x04.toByte())
            ) break
            fun u16(o: Int) = (apk[o].toInt() and 0xFF) or ((apk[o + 1].toInt() and 0xFF) shl 8)
            fun u32(o: Int) = (0..3).fold(0L) { acc, i -> acc or ((apk[o + i].toLong() and 0xFF) shl (8 * i)) }
            val nameLen = u16(pos + 26)
            val extraLen = u16(pos + 28)
            val entryName = String(apk, pos + 30, nameLen, Charsets.UTF_8)
            val dataStart = pos + 30 + nameLen + extraLen
            if (entryName == name) return dataStart.toLong()
            pos = (dataStart + u32(pos + 18)).toInt()
        }
        error("entry $name not found")
    }

    /**
     * A deterministic stand-in for Capstone/Keystone: decodes the synthetic code words the ELF
     * builder writes and assembles the few forms the patch test uses. The real engine is
     * verified against real libraries in the design doc's harness notes.
     */
    private object FakeNativeEngine : NativeEngine {
        override fun disassemble(
            arch: NativeArch, mode: NativeMode, bytes: ByteArray, address: Long, count: Int,
        ): List<NativeInsn> {
            val size = if (mode == NativeMode.THUMB) 2 else 4
            val out = mutableListOf<NativeInsn>()
            var at = 0
            while (at + size <= bytes.size && out.size < count) {
                val word = (0 until size).fold(0L) { acc, i ->
                    acc or ((bytes[at + i].toLong() and 0xff) shl (8 * i))
                }
                val (mnemonic, operands) = when {
                    arch == NativeArch.ARM64 && word == 0xd65f03c0L -> "ret" to ""
                    arch == NativeArch.ARM64 && word and 0xfc000000L == 0x94000000L -> {
                        val imm = ((word and 0x3ffffffL) shl 38) shr 36
                        "bl" to "#0x${(address + at + imm).toString(16)}"
                    }
                    arch == NativeArch.ARM64 && word and 0x9f000000L == 0x90000000L -> {
                        val imm21 = (((word shr 5) and 0x7ffff) shl 2) or ((word shr 29) and 3)
                        val page = ((address + at) and 0xfffL.inv()) + ((imm21 shl 43) shr 31)
                        "adrp" to "x0, #0x${page.toString(16)}"
                    }
                    arch == NativeArch.ARM64 && word and 0xff000000L == 0x91000000L ->
                        "add" to "x0, x0, #0x${((word shr 10) and 0xfff).toString(16)}"
                    mode == NativeMode.THUMB && word == 0x4770L -> "bx" to "lr"
                    mode == NativeMode.ARM && word == 0xe12fff1eL -> "bx" to "lr"
                    else -> "nop" to ""
                }
                out += NativeInsn(address + at, size, mnemonic, operands, bytes.copyOfRange(at, at + size))
                at += size
            }
            if (out.isEmpty()) throw IllegalArgumentException("nothing decoded")
            return out
        }

        override fun assemble(arch: NativeArch, mode: NativeMode, assembly: String, address: Long): ByteArray =
            when {
                arch == NativeArch.ARM64 && assembly == "mov w0, #7; ret" ->
                    byteArrayOf(0xe0.toByte(), 0x00, 0x80.toByte(), 0x52, 0xc0.toByte(), 0x03, 0x5f, 0xd6.toByte())
                mode == NativeMode.THUMB && assembly == "movs r0, #7; bx lr" ->
                    byteArrayOf(0x07, 0x20, 0x70, 0x47)
                else -> throw IllegalArgumentException("Invalid mnemonic (fake engine)")
            }
    }

    /** Little-endian ELF writer for the synthetic native libraries. */
    private class ElfBuilder(val is64: Boolean, val machine: Int) {
        val bytes = mutableListOf<Byte>()
        fun pad(to: Int) { while (bytes.size < to) bytes += 0 }
        fun u8(v: Int) { bytes += v.toByte() }
        fun u16(v: Int) { u8(v); u8(v shr 8) }
        fun u32(v: Long) { for (i in 0 until 4) u8((v shr (8 * i)).toInt()) }
        fun u64(v: Long) { for (i in 0 until 8) u8((v shr (8 * i)).toInt()) }
        fun word(v: Long) { if (is64) u64(v) else u32(v) }
        fun raw(data: ByteArray) { data.forEach { bytes += it } }
        fun build(): ByteArray = bytes.toByteArray()
    }

    /**
     * native.apk: an ARM64 library whose check() adrp-references "premium mode" and calls
     * helper(), plus an ARM32 library with a Thumb function and an unlabelled code address.
     */
    private fun writeNativeApk(file: File) {
        ZipOutputStream(file.outputStream()).use { zip ->
            fun entry(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
            }
            entry("AndroidManifest.xml", "<manifest package=\"com.example.native\"/>".toByteArray())
            entry("lib/arm64-v8a/libcheck.so", arm64Library())
            entry("lib/armeabi-v7a/libthumb.so", arm32Library())
        }
    }

    private fun arm64Library(): ByteArray {
        // Layout: ehdr+phdr 0x00, .dynstr 0x100, .dynsym 0x180, .rodata 0x200 ("premium mode"),
        // .text 0x1000 (check at 0x1000, helper at 0x1020), .shstrtab 0x1100, sections 0x1200.
        val dynstr = "\u0000check\u0000helper\u0000libcheck.so\u0000".toByteArray(Charsets.UTF_8)
        val shstr = "\u0000.dynstr\u0000.dynsym\u0000.rodata\u0000.text\u0000.shstrtab\u0000"
            .toByteArray(Charsets.UTF_8)
        val b = ElfBuilder(is64 = true, machine = 183)
        b.raw(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0))
        b.pad(16)
        b.u16(3); b.u16(183); b.u32(1) // type, machine, version
        b.u64(0); b.u64(64); b.u64(0x1200) // entry, phoff, shoff
        b.u32(0); b.u16(64); b.u16(56); b.u16(1); b.u16(64); b.u16(6); b.u16(5)
        // One PT_LOAD covering the file.
        b.u32(1); b.u32(5); b.u64(0); b.u64(0); b.u64(0); b.u64(0x1400); b.u64(0x1400); b.u64(0x1000)
        b.pad(0x100); b.raw(dynstr)
        b.pad(0x180)
        fun symbol(name: Int, info: Int, value: Long, size: Long) {
            b.u32(name.toLong()); b.u8(info); b.u8(0); b.u16(4); b.u64(value); b.u64(size)
        }
        symbol(0, 0, 0, 0)
        symbol(1, 0x12, 0x1000, 0x20) // check, global function
        symbol(7, 0x12, 0x1020, 0x8) // helper
        b.pad(0x200); b.raw("premium mode\u0000".toByteArray(Charsets.UTF_8))
        b.pad(0x1000)
        // check: adrp x0, 0x0 (page of .rodata); add x0, x0, #0x200; bl helper; ret; nops to 0x1020.
        b.u32(0xf0ffffe0); b.u32(0x91080000); b.u32(0x94000006); b.u32(0xd65f03c0)
        repeat(4) { b.u32(0xd503201f) }
        // helper: ret; nop.
        b.u32(0xd65f03c0); b.u32(0xd503201f)
        b.pad(0x1100); b.raw(shstr)
        b.pad(0x1200)
        fun section(name: Int, type: Int, flags: Long, address: Long, offset: Long, size: Long, link: Int, entsize: Long) {
            b.u32(name.toLong()); b.u32(type.toLong()); b.u64(flags); b.u64(address); b.u64(offset)
            b.u64(size); b.u32(link.toLong()); b.u32(0); b.u64(8); b.u64(entsize)
        }
        section(0, 0, 0, 0, 0, 0, 0, 0)
        section(1, 3, 2, 0x100, 0x100, dynstr.size.toLong(), 0, 0) // .dynstr
        section(9, 11, 2, 0x180, 0x180, 72, 1, 24) // .dynsym
        section(17, 1, 2, 0x200, 0x200, 13, 0, 0) // .rodata
        section(25, 1, 6, 0x1000, 0x1000, 0x28, 0, 0) // .text
        section(31, 3, 0, 0, 0x1100, shstr.size.toLong(), 0, 0) // .shstrtab
        return b.build()
    }

    private fun arm32Library(): ByteArray {
        // ELF32 ARM: .dynstr 0x100, .dynsym 0x140, .text 0x1000 (thumb_fn at 0x1001, 4 bytes),
        // .shstrtab 0x1100, sections 0x1200. No mapping symbols, so a bare address has no mode.
        val dynstr = "\u0000thumb_fn\u0000".toByteArray(Charsets.UTF_8)
        val shstr = "\u0000.dynstr\u0000.dynsym\u0000.text\u0000.shstrtab\u0000".toByteArray(Charsets.UTF_8)
        val b = ElfBuilder(is64 = false, machine = 40)
        b.raw(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 1, 1, 1, 0))
        b.pad(16)
        b.u16(3); b.u16(40); b.u32(1)
        b.u32(0); b.u32(52); b.u32(0x1200)
        b.u32(0x5000000); b.u16(52); b.u16(32); b.u16(1); b.u16(40); b.u16(5); b.u16(4)
        b.u32(1); b.u32(0); b.u32(0); b.u32(0); b.u32(0x1400); b.u32(0x1400); b.u32(5); b.u32(0x1000)
        b.pad(0x100); b.raw(dynstr)
        b.pad(0x140)
        fun symbol(name: Int, info: Int, value: Long, size: Long) {
            b.u32(name.toLong()); b.u32(value); b.u32(size); b.u8(info); b.u8(0); b.u16(3)
        }
        symbol(0, 0, 0, 0)
        symbol(1, 0x12, 0x1001, 4) // thumb_fn: Thumb bit set
        b.pad(0x1000)
        b.u16(0x2001); b.u16(0x4770) // movs r0, #1; bx lr
        b.pad(0x1100); b.raw(shstr)
        b.pad(0x1200)
        fun section(name: Int, type: Int, flags: Long, address: Long, offset: Long, size: Long, link: Int, entsize: Long) {
            b.u32(name.toLong()); b.u32(type.toLong()); b.u32(flags); b.u32(address); b.u32(offset)
            b.u32(size); b.u32(link.toLong()); b.u32(0); b.u32(4); b.u32(entsize)
        }
        section(0, 0, 0, 0, 0, 0, 0, 0)
        section(1, 3, 2, 0x100, 0x100, dynstr.size.toLong(), 0, 0)
        section(9, 11, 2, 0x140, 0x140, 32, 1, 16)
        section(17, 1, 6, 0x1000, 0x1000, 4, 0, 0)
        section(23, 3, 0, 0, 0x1100, shstr.size.toLong(), 0, 0)
        return b.build()
    }

    @Test
    fun `native inspect, items, map, disassemble, xref and cfg`() = runTest {
        run(ApkTools.OPEN, "path" to "native.apk")

        val inspect = run(ApkTools.NATIVE_INSPECT, "library" to "check")
        assertFalse(inspect.isError, inspect.content)
        assertTrue("ELF64 little-endian, ARM64 (AArch64), ABI arm64-v8a" in inspect.content, inspect.content)
        assertTrue("functions found: 2" in inspect.content, inspect.content)
        assertTrue(".text" in inspect.content, inspect.content)

        val strings = run(ApkTools.NATIVE_READ_ITEMS, "library" to "libcheck.so", "kind" to "strings")
        assertTrue("0x200  premium mode" in strings.content, strings.content)

        val functions = run(ApkTools.NATIVE_READ_ITEMS, "library" to "check", "kind" to "functions")
        assertTrue("0x1000  32  check" in functions.content, functions.content)
        assertTrue("0x1020  8  helper" in functions.content, functions.content)

        val mapped = run(ApkTools.NATIVE_MAP_ADDRESS, "library" to "check", "address" to "0x1020")
        assertTrue("virtual address 0x1020 = file offset 0x1020" in mapped.content, mapped.content)
        assertTrue("inside symbol helper" in mapped.content, mapped.content)

        val unmapped = run(ApkTools.NATIVE_MAP_ADDRESS, "library" to "check", "address" to "0x9000")
        assertTrue(unmapped.isError && "not mapped" in unmapped.content, unmapped.content)

        val disasm = run(ApkTools.NATIVE_DISASSEMBLE, "library" to "check", "target" to "check", "count" to 4)
        assertFalse(disasm.isError, disasm.content)
        assertTrue("adrp x0, #0x0" in disasm.content, disasm.content)
        assertTrue("\"premium mode\"" in disasm.content, disasm.content)
        assertTrue("bl #0x1020" in disasm.content && "helper" in disasm.content, disasm.content)

        val xrefString = run(ApkTools.NATIVE_XREF, "library" to "check", "target" to "string:premium mode")
        assertTrue("adrp+add data reference" in xrefString.content, xrefString.content)
        assertTrue("in check" in xrefString.content, xrefString.content)

        val xrefHelper = run(ApkTools.NATIVE_XREF, "library" to "check", "target" to "helper")
        assertTrue("branch/call" in xrefHelper.content, xrefHelper.content)

        val cfg = run(ApkTools.NATIVE_FUNCTION_CFG, "library" to "check", "target" to "check")
        assertFalse(cfg.isError, cfg.content)
        assertTrue("basic blocks" in cfg.content, cfg.content)
        assertTrue("edges:" in cfg.content, cfg.content)

        // ARM32: the Thumb bit on the symbol decides the mode; a bare address refuses to guess.
        val thumb = run(ApkTools.NATIVE_DISASSEMBLE, "library" to "thumb", "target" to "thumb_fn")
        assertFalse(thumb.isError, thumb.content)
        assertTrue("Thumb, from the symbol's Thumb bit" in thumb.content, thumb.content)
        assertTrue("bx lr" in thumb.content, thumb.content)

        val bare = run(ApkTools.NATIVE_DISASSEMBLE, "library" to "thumb", "target" to "0x1010")
        assertTrue(bare.isError && "Cannot tell whether" in bare.content, bare.content)
        val forced = run(
            ApkTools.NATIVE_DISASSEMBLE, "library" to "thumb", "target" to "0x1010", "mode" to "thumb",
        )
        assertFalse(forced.isError, forced.content)

        val missing = run(ApkTools.NATIVE_INSPECT, "library" to "nope")
        assertTrue(missing.isError && "No native library" in missing.content, missing.content)
    }

    @Test
    fun `native patch instructions and string, with guards`() = runTest {
        run(ApkTools.EDIT_OPEN, "path" to "native.apk")

        val patched = run(
            ApkTools.NATIVE_PATCH_INSTRUCTIONS, "entry" to "lib/arm64-v8a/libcheck.so",
            "address" to "check", "assembly" to "mov w0, #7; ret",
        )
        assertFalse(patched.isError, patched.content)
        assertTrue("assembled to e0008052c0035fd6" in patched.content, patched.content)

        val guard = run(
            ApkTools.NATIVE_PATCH_INSTRUCTIONS, "entry" to "lib/arm64-v8a/libcheck.so",
            "address" to "helper", "assembly" to "mov w0, #7; ret", "expected_hex" to "deadbeef",
        )
        assertTrue(guard.isError && "not the expected" in guard.content, guard.content)

        val badAsm = run(
            ApkTools.NATIVE_PATCH_INSTRUCTIONS, "entry" to "lib/arm64-v8a/libcheck.so",
            "address" to "helper", "assembly" to "frobnicate",
        )
        assertTrue(badAsm.isError && "Keystone could not assemble" in badAsm.content, badAsm.content)

        val thumbPatch = run(
            ApkTools.NATIVE_PATCH_INSTRUCTIONS, "entry" to "lib/armeabi-v7a/libthumb.so",
            "address" to "thumb_fn", "assembly" to "movs r0, #7; bx lr",
        )
        assertFalse(thumbPatch.isError, thumbPatch.content)
        assertTrue("assembled to 07207047" in thumbPatch.content, thumbPatch.content)

        val string = run(
            ApkTools.NATIVE_PATCH_STRING, "entry" to "lib/arm64-v8a/libcheck.so",
            "find" to "premium mode", "replace" to "free mode",
        )
        assertFalse(string.isError, string.content)
        assertTrue("NUL-padded" in string.content, string.content)

        val overflow = run(
            ApkTools.NATIVE_PATCH_STRING, "entry" to "lib/arm64-v8a/libcheck.so",
            "find" to "free mode", "replace" to "a much longer replacement string",
        )
        assertTrue(overflow.isError && "cannot be patched in place" in overflow.content, overflow.content)

        val check = run(ApkTools.EDIT_CHECK)
        assertTrue("Edit check OK" in check.content, check.content)
        assertTrue("re-parses as ELF" in check.content, check.content)

        val built = run(ApkTools.BUILD)
        assertFalse(built.isError, built.content)
        run(ApkTools.OPEN, "path" to "native-edited.apk")
        val disasm = run(ApkTools.NATIVE_DISASSEMBLE, "library" to "check", "target" to "check", "count" to 2)
        assertTrue("e0008052" in disasm.content, disasm.content)
        val strings = run(ApkTools.NATIVE_READ_ITEMS, "library" to "check", "kind" to "strings")
        assertTrue("free mode" in strings.content, strings.content)
    }

    @Test
    fun `reads allowed by default, edits ask, classified, and found on demand only`() = runTest {
        assertEquals(ApkTools.ALL, tools.keys)
        for (tool in tools.values) {
            if (tool.spec.name in ApkTools.EDIT_TOOLS) {
                assertEquals(ToolRisk.WRITE, tool.risk, tool.spec.name)
                assertEquals(ToolPolicy.ASK, tool.defaultPolicy, tool.spec.name)
                assertFalse(tool.isObservation(JsonObject(emptyMap())), tool.spec.name)
                assertEquals(ToolCapability.LOCAL, ToolCapability.of(tool.spec.name), tool.spec.name)
            } else {
                assertEquals(ToolRisk.READ, tool.risk, tool.spec.name)
                assertEquals(ToolPolicy.ALLOW, tool.defaultPolicy, tool.spec.name)
                assertTrue(tool.isObservation(JsonObject(emptyMap())), tool.spec.name)
                assertEquals(ToolCapability.READ, ToolCapability.of(tool.spec.name), tool.spec.name)
            }
            assertTrue(tool.spec.name in ToolDiscovery.DISCOVERY_ONLY, tool.spec.name)
            assertFalse(tool.spec.name in ToolDiscovery.CORE_V1, tool.spec.name)
            assertFalse(tool.spec.name in ToolDiscovery.CORE_V2, tool.spec.name)
        }
        // find_tools names the APK group so the model can discover the tools.
        assertTrue("APK inspection and editing" in ToolDiscovery.categories(ApkTools.ALL), ToolDiscovery.categories(ApkTools.ALL))
    }
}
