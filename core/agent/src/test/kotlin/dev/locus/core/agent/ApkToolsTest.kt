package dev.locus.core.agent

import dev.locus.core.agent.tools.Workspace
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
 * it and the summary says so; binary-manifest, resource-table and dex-string reading are exercised
 * against a real APK in the design doc's verification notes.
 */
class ApkToolsTest {
    private val base: File = Files.createTempDirectory("locus-apk").toFile()
    private val ws = Workspace(File(base, "workspace"), File(base, "trash"))
    private val tools = apkTools(ws).associateBy { it.spec.name }

    init {
        writeApk(File(ws.base, "sample.apk"))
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
            entry("lib/arm64-v8a/libsample.so", byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0))
            entry("classes.dex", "dex\n038\u0000not-a-real-dex".toByteArray())
            repeat(extraEntries) { entry("assets/file-%04d.txt".format(it), "entry $it".toByteArray()) }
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
    fun `reads, allowed by default, classified, and found on demand only`() = runTest {
        assertEquals(ApkTools.ALL, tools.keys)
        for (tool in tools.values) {
            assertEquals(ToolRisk.READ, tool.risk, tool.spec.name)
            assertEquals(ToolPolicy.ALLOW, tool.defaultPolicy, tool.spec.name)
            assertTrue(tool.isObservation(JsonObject(emptyMap())), tool.spec.name)
            assertEquals(ToolCapability.READ, ToolCapability.of(tool.spec.name), tool.spec.name)
            assertTrue(tool.spec.name in ToolDiscovery.DISCOVERY_ONLY, tool.spec.name)
            assertFalse(tool.spec.name in ToolDiscovery.CORE_V1, tool.spec.name)
            assertFalse(tool.spec.name in ToolDiscovery.CORE_V2, tool.spec.name)
        }
        // The find_tools categories line an existing chat sends doesn't change.
        val others = listOf("weather", "wikipedia", "run_command")
        assertEquals(ToolDiscovery.categories(others), ToolDiscovery.categories(others + ApkTools.ALL))
    }
}
