package dev.locus.core.agent.tools.apk

import dev.locus.core.agent.ObjectSchema
import dev.locus.core.agent.Tool
import dev.locus.core.agent.ToolException
import dev.locus.core.agent.ToolResult
import dev.locus.core.agent.int
import dev.locus.core.agent.str
import dev.locus.core.agent.tools.Workspace
import dev.locus.core.model.ApkTools
import dev.locus.core.model.ToolRisk
import dev.locus.core.model.ToolSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * The APK tools (docs/design/apk-tools.md): read an Android app package (APK) from the workspace —
 * its manifest, entries, resources, dex code and native libraries — without installing it, and
 * edit a copy into a new signed APK. The read tools are [ToolRisk.READ] observations allowed by
 * default; the edit tools are [ToolRisk.WRITE] and ask before they act, and the original APK is
 * never overwritten. Found on demand: they are in [dev.locus.core.agent.ToolDiscovery.DISCOVERY_ONLY].
 * Disassembly and assembly come from [NativeEngine] (Capstone/Keystone over JNI in core/native),
 * passed in because this module is plain JVM; without it those tools refuse explicitly.
 *
 * One [ApkSessions] is shared by the tools: apk_open starts a read session, apk_edit_open an edit
 * session, and long results page through apk_continue instead of flooding the context.
 */
fun apkTools(ws: Workspace, engine: NativeEngine? = null): List<Tool> {
    val sessions = ApkSessions(engine)
    return listOf(
        ApkOpen(ws, sessions), ApkListAvailable(ws), ApkList(sessions), ApkSearch(sessions),
        ApkReadText(sessions), ApkReadBytes(sessions), ApkResourceRead(sessions),
        ApkDexOutlineClass(sessions), ApkDexXref(sessions), ApkResourceXref(sessions),
        ApkNativeInspect(sessions), ApkNativeReadItems(sessions), ApkNativeMapAddress(sessions),
        ApkNativeXref(sessions, engine), ApkNativeDisassemble(sessions, engine),
        ApkNativeFunctionCfg(sessions, engine),
        ApkContinue(sessions), ApkClose(sessions),
        ApkEditOpen(ws, sessions), ApkEditText(sessions), ApkEditResource(sessions),
        ApkPatchBytes(sessions), ApkNativePatchInstructions(sessions),
        ApkNativePatchString(sessions), ApkEditCheck(sessions), ApkBuild(ws, sessions),
    )
}

/** Open sessions and pending result pages, keyed by the ids handed to the model. */
internal class ApkSessions(private val engine: NativeEngine? = null) {
    private val sessions = LinkedHashMap<String, ApkSession>()
    private val editSessions = LinkedHashMap<String, ApkEditSession>()
    private val pages = LinkedHashMap<String, List<String>>()
    private var nextSession = 1
    private var nextEditSession = 1
    private var nextPage = 1

    @Synchronized
    fun open(displayPath: String, file: File): ApkSession {
        // Reopening the same path replaces its session, so ids stay meaningful and files close.
        sessions.values.filter { it.displayPath == displayPath }.forEach { it.close(); sessions.remove(it.id) }
        if (sessions.size >= MAX_SESSIONS) {
            val oldest = sessions.values.first()
            oldest.close(); sessions.remove(oldest.id)
        }
        val session = ApkSession("apk-${nextSession++}", displayPath, file)
        sessions[session.id] = session
        return session
    }

    @Synchronized
    fun session(id: String?): ApkSession {
        if (id.isNullOrBlank()) {
            return sessions.values.lastOrNull()
                ?: throw ToolException("No APK is open. Call apk_open with a workspace path first (apk_list_available_apks lists them).")
        }
        return sessions[id] ?: throw ToolException(
            "No open APK session '$id'. Open sessions: ${sessions.keys.joinToString().ifEmpty { "none" }}. Call apk_open first.",
        )
    }

    @Synchronized
    fun openEdit(displayPath: String, file: File): ApkEditSession {
        editSessions.values.filter { it.displayPath == displayPath }.forEach { it.close(); editSessions.remove(it.id) }
        if (editSessions.size >= MAX_SESSIONS) {
            val oldest = editSessions.values.first()
            oldest.close(); editSessions.remove(oldest.id)
        }
        val id = "edit-${nextEditSession++}"
        val session = ApkEditSession(id, displayPath, file, ApkSession(id, displayPath, file), engine)
        editSessions[id] = session
        return session
    }

    @Synchronized
    fun editSession(id: String?): ApkEditSession {
        if (id.isNullOrBlank()) {
            return editSessions.values.lastOrNull()
                ?: throw ToolException("No APK edit session is open. Call apk_edit_open with a workspace path first.")
        }
        return editSessions[id] ?: throw ToolException(
            "No open APK edit session '$id'. Open edit sessions: ${editSessions.keys.joinToString().ifEmpty { "none" }}. Call apk_edit_open first.",
        )
    }

    @Synchronized
    fun close(id: String?): String {
        val session = session(id)
        sessions.remove(session.id)
        session.close()
        return "Closed ${session.displayPath} (session ${session.id})."
    }

    /**
     * The first page of [lines]; when more remain they are kept under a cursor the model passes to
     * apk_continue. Pages are capped by characters, never splitting a line.
     */
    @Synchronized
    fun page(lines: List<String>): String {
        if (lines.sumOf { it.length + 1 } <= PAGE_CHARS) return lines.joinToString("\n")
        val (head, rest) = splitPage(lines)
        val cursor = "page-${nextPage++}"
        if (pages.size >= MAX_PAGES) pages.remove(pages.keys.first())
        pages[cursor] = rest
        return head.joinToString("\n") +
            "\n… ${rest.size} more line(s). Call apk_continue with cursor \"$cursor\" for the next page."
    }

    @Synchronized
    fun continuePage(cursor: String): String {
        val lines = pages.remove(cursor)
            ?: throw ToolException("No pending page '$cursor'. It may already have been read, or the result was complete. Re-run the tool that produced it.")
        return page(lines)
    }

    private fun splitPage(lines: List<String>): Pair<List<String>, List<String>> {
        var chars = 0
        var at = 0
        while (at < lines.size && (at == 0 || chars + lines[at].length + 1 <= PAGE_CHARS)) {
            chars += lines[at].length + 1
            at++
        }
        return lines.subList(0, at) to lines.subList(at, lines.size)
    }

    companion object {
        const val PAGE_CHARS = 12_000
        private const val MAX_SESSIONS = 4
        private const val MAX_PAGES = 16
    }
}

private abstract class ApkTool(protected val sessions: ApkSessions) : Tool {
    override val risk = ToolRisk.READ
    override val pagesOwnOutput = true

    protected fun arg(args: JsonObject, key: String): String =
        args.str(key)?.takeIf { it.isNotBlank() } ?: throw ToolException("Missing '$key'.")

    protected suspend fun result(block: () -> List<String>): ToolResult = withContext(Dispatchers.IO) {
        try {
            ToolResult(sessions.page(block()))
        } catch (e: ApkException) {
            throw ToolException(e.message ?: "The APK could not be read.")
        }
    }
}

private class ApkOpen(private val ws: Workspace, sessions: ApkSessions) : ApkTool(sessions) {
    override val runsAlone = true
    override val spec = ToolSpec(
        ApkTools.OPEN,
        "Open an Android app package (APK) from the workspace and inspect it without installing: package, label, " +
            "version, SDK levels, permissions, components, dex files and native libraries. Start here, then use " +
            "apk_list, apk_search, apk_read_text (AndroidManifest.xml decodes to readable XML), apk_read_bytes, " +
            "apk_resource_read, apk_dex_outline_class, apk_dex_xref, apk_resource_xref and the apk_native_* " +
            "tools (inspect, disassemble and cross-reference its .so libraries) on the session. " +
            "The APK file is never changed.",
        ObjectSchema().string("path", "Workspace path of the .apk file, such as \"downloads/app.apk\".").build(),
    )

    override fun describe(args: JsonObject) = "Open APK ${args.str("path") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val path = arg(args, "path")
        return result {
            val file = ws.resolve(path)
            if (!file.isFile) {
                throw ToolException("No file '$path' in the workspace. apk_list_available_apks lists the APKs there.")
            }
            sessions.open(ws.relative(file), file).summary()
        }
    }
}

private class ApkListAvailable(private val ws: Workspace) : Tool {
    override val risk = ToolRisk.READ
    override val pagesOwnOutput = true
    override val spec = ToolSpec(
        ApkTools.LIST_AVAILABLE,
        "List the Android app packages (.apk files) in the workspace that apk_open can open, with their sizes.",
        ObjectSchema().build(),
    )

    override fun describe(args: JsonObject) = "List APK files in the workspace"

    override suspend fun execute(args: JsonObject): ToolResult = withContext(Dispatchers.IO) {
        val found = mutableListOf<File>()
        ws.root.walkTopDown()
            .onEnter { dir -> dir == ws.root || (dir.name != ".git" && dir.name != ".locus") }
            .maxDepth(MAX_DEPTH)
            .filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            .take(MAX_LISTED + 1)
            .forEach { found += it }
        if (found.isEmpty()) {
            return@withContext ToolResult(
                "No .apk files in the workspace. Download or copy one into the workspace, then apk_open it.",
            )
        }
        val lines = mutableListOf("${minOf(found.size, MAX_LISTED)} APK file(s) in the workspace:")
        found.take(MAX_LISTED).sortedBy { ws.relative(it) }.forEach {
            lines += "${ws.relative(it)}  ${it.length()} bytes"
        }
        if (found.size > MAX_LISTED) lines += "… and more; narrow with list_files."
        ToolResult(lines.joinToString("\n"))
    }

    companion object {
        private const val MAX_DEPTH = 6
        private const val MAX_LISTED = 200
    }
}

private class ApkList(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.LIST,
        "List the entries (files) inside the open APK: name, uncompressed size, and whether stored or deflated. " +
            "Narrow with prefix (such as \"lib/\" or \"res/\") or contains. Long lists page through apk_continue.",
        ObjectSchema()
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .string("prefix", "Only entries whose name starts with this, such as \"lib/arm64-v8a/\".", required = false)
            .string("contains", "Only entries whose name contains this text (case-insensitive).", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "List APK entries"

    override suspend fun execute(args: JsonObject): ToolResult = result {
        sessions.session(args.str("session")).list(args.str("prefix"), args.str("contains"))
    }
}

private class ApkSearch(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.SEARCH,
        "Search inside the open APK (Android app package): entry names, text entries, resource names and string " +
            "values, and dex strings (the app's code strings: URLs, class names, messages). Scope is all (default), " +
            "names, text, resources or dex. Case-insensitive substring match.",
        ObjectSchema()
            .string("query", "Text to search for, such as \"api.example.com\" or \"login\".")
            .string("scope", "all, names, text, resources or dex. Default all.", required = false)
            .integer("max_results", "Most matches to return, 1 to ${ApkSession.MAX_SEARCH_RESULTS}. Default 200.")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Search APK for ${args.str("query") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val query = arg(args, "query")
        val scope = (args.str("scope") ?: "all").lowercase()
        if (scope !in SCOPES) throw ToolException("scope must be one of ${SCOPES.joinToString()}, not '$scope'.")
        val max = args.int("max_results") ?: 200
        if (max !in 1..ApkSession.MAX_SEARCH_RESULTS) {
            throw ToolException("max_results must be between 1 and ${ApkSession.MAX_SEARCH_RESULTS}, not $max.")
        }
        return result { sessions.session(args.str("session")).search(query, scope, max) }
    }

    companion object {
        private val SCOPES = setOf("all", "names", "text", "resources", "dex")
    }
}

private class ApkReadText(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.READ_TEXT,
        "Read one entry of the open APK as text. AndroidManifest.xml and compiled res XML files (binary XML) decode " +
            "to readable XML with resource references resolved; plain text entries return as UTF-8. Binary entries " +
            "are refused: use apk_read_bytes for those. Long output pages through apk_continue.",
        ObjectSchema()
            .string("entry", "Entry name inside the APK, such as \"AndroidManifest.xml\" or \"assets/config.json\".")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Read ${args.str("entry") ?: "entry"} from APK"

    override suspend fun execute(args: JsonObject): ToolResult {
        val entry = arg(args, "entry")
        return result { sessions.session(args.str("session")).readText(entry) }
    }
}

private class ApkReadBytes(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.READ_BYTES,
        "Read a byte range of one entry of the open APK as a hex dump with ASCII, 16 bytes per line. For native " +
            "libraries, dex headers and other binary entries. At most ${ApkSession.MAX_HEX_BYTES} bytes per call; " +
            "page through a large entry with offset.",
        ObjectSchema()
            .string("entry", "Entry name inside the APK, such as \"lib/arm64-v8a/libfoo.so\".")
            .integer("offset", "First byte to read, 0-based. Default 0.")
            .integer("length", "Bytes to read, 1 to ${ApkSession.MAX_HEX_BYTES}. Default 512.")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Read bytes of ${args.str("entry") ?: "entry"} from APK"

    override suspend fun execute(args: JsonObject): ToolResult {
        val entry = arg(args, "entry")
        val offset = args.int("offset") ?: 0
        val length = args.int("length") ?: 512
        return result { sessions.session(args.str("session")).readBytes(entry, offset.toLong(), length) }
    }
}

private class ApkResourceRead(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.RESOURCE_READ,
        "Read one resource from the open APK's resource table (resources.arsc) by reference (@string/app_name, " +
            "@color/primary, @style/Theme) or hex id (0x7f0f0114). Shows every configuration's value (default, " +
            "locales, densities). Find resource names with apk_search scope resources.",
        ObjectSchema()
            .string("reference", "Resource reference such as \"@string/app_name\" or a hex id such as \"0x7f0f0114\".")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Read APK resource ${args.str("reference") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val reference = arg(args, "reference")
        return result { sessions.session(args.str("session")).resourceRead(reference) }
    }
}

private class ApkDexOutlineClass(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.DEX_OUTLINE_CLASS,
        "Outline one class in the open APK's dex code: access flags, superclass, interfaces, annotations, " +
            "fields with types and constant values, and method signatures with instruction counts. Give a full " +
            "name (com.example.MainActivity), a descriptor (Lcom/example/MainActivity;), or a simple/partial " +
            "name — an ambiguous name returns the candidate classes instead. Multi-dex aware.",
        ObjectSchema()
            .string("class", "Class name, such as \"com.example.MainActivity\" or just \"MainActivity\".")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Outline APK class ${args.str("class") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val query = arg(args, "class")
        return result { sessions.session(args.str("session")).dexOutlineClass(query) }
    }
}

private class ApkDexXref(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.DEX_XREF,
        "Cross-references in the open APK's dex code: who calls a method, who uses a field, who references a " +
            "class (including subclasses), or which methods use a string. Targets: \"com.example.Foo\" (class), " +
            "\"com.example.Foo#bar\" (method or field; every overload), \"Lcom/example/Foo;->bar(I)V\" (exact " +
            "method), \"Lcom/example/Foo;->count:I\" (exact field), \"string:exact text\". Sites are aggregated " +
            "per referring method with the instruction kinds. The first call builds the dex index; later calls reuse it.",
        ObjectSchema()
            .string("target", "Class, Class#member, descriptor, or string:exact text.")
            .string("kind", "auto, class, method, field or string. Default auto.", required = false)
            .integer("max_results", "Most referring sites to return, 1 to ${ApkSession.MAX_SEARCH_RESULTS}. Default 200.")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Dex xref ${args.str("target") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val target = arg(args, "target")
        val kind = (args.str("kind") ?: "auto").lowercase()
        if (kind !in KINDS) throw ToolException("kind must be one of ${KINDS.joinToString()}, not '$kind'.")
        val max = args.int("max_results") ?: 200
        if (max !in 1..ApkSession.MAX_SEARCH_RESULTS) {
            throw ToolException("max_results must be between 1 and ${ApkSession.MAX_SEARCH_RESULTS}, not $max.")
        }
        return result { sessions.session(args.str("session")).dexXref(target, kind, max) }
    }

    companion object {
        private val KINDS = setOf("auto", "class", "method", "field", "string")
    }
}

private class ApkResourceXref(sessions: ApkSessions) : ApkTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.RESOURCE_XREF,
        "Where one resource of the open APK is referenced: from binary XML (the manifest and compiled res XML), " +
            "from other resources (aliases, styles, arrays), and from dex code (integer constants and R-class " +
            "field values). Give a reference (@string/app_name, @layout/main) or a hex id (0x7f0f0114). " +
            "Find resource names with apk_search scope resources; read values with apk_resource_read.",
        ObjectSchema()
            .string("reference", "Resource reference such as \"@string/app_name\" or a hex id such as \"0x7f0f0114\".")
            .integer("max_results", "Most references to return, 1 to ${ApkSession.MAX_SEARCH_RESULTS}. Default 200.")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Resource xref ${args.str("reference") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val reference = arg(args, "reference")
        val max = args.int("max_results") ?: 200
        if (max !in 1..ApkSession.MAX_SEARCH_RESULTS) {
            throw ToolException("max_results must be between 1 and ${ApkSession.MAX_SEARCH_RESULTS}, not $max.")
        }
        return result { sessions.session(args.str("session")).resourceXref(reference, max) }
    }
}

private class ApkContinue(sessions: ApkSessions) : ApkTool(sessions) {
    override val runsAlone = true
    override val spec = ToolSpec(
        ApkTools.CONTINUE,
        "Return the next page of a long APK tool result. Pass the cursor the previous apk_* result ended with.",
        ObjectSchema().string("cursor", "The page cursor from the previous result, such as \"page-3\".").build(),
    )

    override fun describe(args: JsonObject) = "Continue APK result"

    override suspend fun execute(args: JsonObject): ToolResult {
        val cursor = arg(args, "cursor")
        return withContext(Dispatchers.IO) { ToolResult(sessions.continuePage(cursor)) }
    }
}

private class ApkClose(sessions: ApkSessions) : ApkTool(sessions) {
    override val runsAlone = true
    override val spec = ToolSpec(
        ApkTools.CLOSE,
        "Close the open APK session and free its resources. The APK file itself is never changed.",
        ObjectSchema()
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Close APK"

    override suspend fun execute(args: JsonObject): ToolResult =
        withContext(Dispatchers.IO) { ToolResult(sessions.close(args.str("session"))) }
}


private abstract class ApkNativeTool(sessions: ApkSessions) : ApkTool(sessions) {
    protected fun library(args: JsonObject): String = arg(args, "library")

    protected fun maxResults(args: JsonObject): Int {
        val max = args.int("max_results") ?: 200
        if (max !in 1..ApkSession.MAX_SEARCH_RESULTS) {
            throw ToolException("max_results must be between 1 and ${ApkSession.MAX_SEARCH_RESULTS}, not $max.")
        }
        return max
    }
}

private class ApkNativeInspect(sessions: ApkSessions) : ApkNativeTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_INSPECT,
        "Inspect one native library (.so) in the open APK: ELF architecture and ABI, sections, segments, " +
            "needed libraries, exported/imported dynamic symbols, JNI entry points, build-id, whether it is " +
            "stripped, and how many functions were found. Start here for native code, then " +
            "apk_native_read_items, apk_native_disassemble and apk_native_xref.",
        ObjectSchema()
            .string("library", "Library entry or name, such as \"lib/arm64-v8a/libfoo.so\", \"libfoo.so\" or \"foo\".")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Inspect native library ${args.str("library") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult =
        result { sessions.session(args.str("session")).nativeInspect(library(args)) }
}

private class ApkNativeReadItems(sessions: ApkSessions) : ApkNativeTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_READ_ITEMS,
        "List items of one native library in the open APK. kind=strings: printable strings with addresses. " +
            "kind=symbols: symbols with address, size and kind. kind=relocations: relocation entries. " +
            "kind=functions: functions found from symbols, .eh_frame and .ARM.exidx. Narrow with contains; " +
            "long lists page through apk_continue.",
        ObjectSchema()
            .string("library", "Library entry or name, such as \"lib/arm64-v8a/libfoo.so\" or \"foo\".")
            .string("kind", "strings, symbols, relocations or functions.")
            .string("contains", "Only items whose text contains this (case-insensitive).", required = false)
            .integer("max_results", "Most items to return, 1 to ${ApkSession.MAX_SEARCH_RESULTS}. Default 200.")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) =
        "List ${args.str("kind") ?: "items"} of native library ${args.str("library") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val kind = arg(args, "kind").lowercase()
        if (kind !in KINDS) throw ToolException("kind must be one of ${KINDS.joinToString()}, not '$kind'.")
        val max = maxResults(args)
        return result {
            sessions.session(args.str("session")).nativeReadItems(library(args), kind, args.str("contains"), max)
        }
    }

    companion object {
        private val KINDS = setOf("strings", "symbols", "relocations", "functions")
    }
}

private class ApkNativeMapAddress(sessions: ApkSessions) : ApkNativeTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_MAP_ADDRESS,
        "Map between virtual address and file offset in one native library of the open APK, naming the " +
            "section, segment, containing symbol and any string there. Give exactly one of address " +
            "(virtual address, 0x1234) or offset (file offset).",
        ObjectSchema()
            .string("library", "Library entry or name, such as \"lib/arm64-v8a/libfoo.so\" or \"foo\".")
            .string("address", "Virtual address, such as \"0x4a10\".", required = false)
            .string("offset", "File offset, such as \"0x3a10\".", required = false)
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Map address in native library ${args.str("library") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult = result {
        sessions.session(args.str("session")).nativeMapAddress(library(args), args.str("address"), args.str("offset"))
    }
}

private class ApkNativeXref(sessions: ApkSessions, private val engine: NativeEngine?) : ApkNativeTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_XREF,
        "Cross-references in one native library of the open APK: who branches/calls a symbol or address, and " +
            "who references a string or data address (adrp pairs on ARM64, rip-relative on x86_64, literal " +
            "loads on ARM32), plus relocation/GOT references. Target is a symbol name, \"string:exact text\", " +
            "or an address (0x1234). Indirect calls through registers are not found; the result says so.",
        ObjectSchema()
            .string("library", "Library entry or name, such as \"lib/arm64-v8a/libfoo.so\" or \"foo\".")
            .string("target", "Symbol name, string:exact text, or address such as \"0x4a10\".")
            .integer("max_results", "Most sites to return, 1 to ${ApkSession.MAX_SEARCH_RESULTS}. Default 200.")
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Native xref ${args.str("target") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val target = arg(args, "target")
        val max = maxResults(args)
        return result { sessions.session(args.str("session")).nativeXref(engine, library(args), target, max) }
    }
}

private class ApkNativeDisassemble(sessions: ApkSessions, private val engine: NativeEngine?) : ApkNativeTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_DISASSEMBLE,
        "Disassemble native code in one library of the open APK (ARM64, ARM32 ARM/Thumb, x86_64) at a symbol " +
            "name or address, with branch targets, symbol names and string references annotated. On ARM32 the " +
            "ARM/Thumb mode comes from the symbol or containing function; when it cannot be determined the " +
            "tool refuses and asks for mode instead of guessing.",
        ObjectSchema()
            .string("library", "Library entry or name, such as \"lib/arm64-v8a/libfoo.so\" or \"foo\".")
            .string("target", "Symbol name such as \"JNI_OnLoad\", or address such as \"0x4a10\".")
            .integer("count", "Instructions to decode, 1 to 2000. Default 64.")
            .string("mode", "ARM32 only: arm, thumb or auto (default auto).", required = false)
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Disassemble ${args.str("target") ?: "…"} in ${args.str("library") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val target = arg(args, "target")
        val count = args.int("count") ?: 64
        if (count !in 1..2000) throw ToolException("count must be between 1 and 2000, not $count.")
        return result {
            sessions.session(args.str("session")).nativeDisassemble(engine, library(args), target, count, args.str("mode"))
        }
    }
}

private class ApkNativeFunctionCfg(sessions: ApkSessions, private val engine: NativeEngine?) : ApkNativeTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_FUNCTION_CFG,
        "The control-flow graph of one native function in the open APK: basic blocks with their instructions " +
            "and edges (branch, fallthrough, return, indirect). Give a symbol name or address; the function's " +
            "extent must be known from a symbol size, .eh_frame or .ARM.exidx.",
        ObjectSchema()
            .string("library", "Library entry or name, such as \"lib/arm64-v8a/libfoo.so\" or \"foo\".")
            .string("target", "Function symbol name or address, such as \"JNI_OnLoad\" or \"0x4a10\".")
            .string("mode", "ARM32 only: arm, thumb or auto (default auto).", required = false)
            .string("session", "Session id from apk_open; omit for the most recently opened APK.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "CFG of ${args.str("target") ?: "…"} in ${args.str("library") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val target = arg(args, "target")
        return result {
            sessions.session(args.str("session")).nativeFunctionCfg(engine, library(args), target, args.str("mode"))
        }
    }
}

/** The phase 3 edit tools: they change a copy of an APK, so they ask before they act. */
private abstract class ApkEditTool(sessions: ApkSessions) : ApkTool(sessions) {
    override val risk = ToolRisk.WRITE
    override val runsAlone = true
}

private class ApkEditOpen(private val ws: Workspace, sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.EDIT_OPEN,
        "Start editing an Android app package (APK) from the workspace. Edits accumulate on a copy; the original " +
            "file is never changed. Then apk_edit_text (manifest and other binary XML, plain text entries), " +
            "apk_edit_resource (resource values), apk_patch_bytes (raw bytes), apk_native_patch_instructions " +
            "and apk_native_patch_string (native code and strings), apk_edit_check to validate, and " +
            "apk_build to write a new aligned, signed APK. Inspect first with apk_open and the read tools.",
        ObjectSchema().string("path", "Workspace path of the .apk file to edit, such as \"downloads/app.apk\".").build(),
    )

    override fun describe(args: JsonObject) = "Start editing APK ${args.str("path") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val path = arg(args, "path")
        return result {
            val file = ws.resolve(path)
            if (!file.isFile) {
                throw ToolException("No file '$path' in the workspace. apk_list_available_apks lists the APKs there.")
            }
            sessions.openEdit(ws.relative(file), file).summary()
        }
    }
}

private class ApkEditText(sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.EDIT_TEXT,
        "Edit one entry of the APK being edited by find/replace. Plain text entries: substring replacement with a " +
            "line diff. Binary XML (AndroidManifest.xml, compiled res XML): string attribute values and text nodes " +
            "are edited and re-encoded; a reference attribute can be retargeted by giving find as the exact " +
            "reference (@string/app_name) and replace as another reference. A label pointing at a string resource " +
            "is changed with apk_edit_resource instead. Read the entry first with apk_read_text.",
        ObjectSchema()
            .string("entry", "Entry name inside the APK, such as \"AndroidManifest.xml\" or \"assets/config.json\".")
            .string("find", "Exact text to find, as apk_read_text shows it.")
            .string("replace", "Replacement text.")
            .string("session", "Edit session id from apk_edit_open; omit for the most recent.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) =
        "Edit ${args.str("entry") ?: "entry"} in APK: \"${args.str("find") ?: "…"}\" -> \"${args.str("replace") ?: "…"}\""

    override suspend fun execute(args: JsonObject): ToolResult {
        val entry = arg(args, "entry")
        val find = args.str("find") ?: throw ToolException("Missing 'find'.")
        val replace = args.str("replace") ?: throw ToolException("Missing 'replace'.")
        return result { sessions.editSession(args.str("session")).editText(entry, find, replace) }
    }
}

private class ApkEditResource(sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.EDIT_RESOURCE,
        "Change one resource's value in the APK being edited, by reference (@string/app_name, @color/primary, " +
            "@bool/feature_on, @integer/max) or hex id. The new value follows the resource's existing type: text " +
            "for strings, true/false for booleans, a number for integers and floats, #RRGGBB/#AARRGGBB for " +
            "colours, @type/name for references. Applies to every configuration unless config narrows it " +
            "(such as \"en\" or \"night\"). Read current values with apk_resource_read first.",
        ObjectSchema()
            .string("reference", "Resource reference such as \"@string/app_name\" or a hex id such as \"0x7f0f0114\".")
            .string("value", "New value, in the resource's own type as described above.")
            .string("config", "Only configurations whose name contains this, such as \"en\". Omit for all.", required = false)
            .string("session", "Edit session id from apk_edit_open; omit for the most recent.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) =
        "Edit APK resource ${args.str("reference") ?: "…"} to \"${args.str("value") ?: "…"}\""

    override suspend fun execute(args: JsonObject): ToolResult {
        val reference = arg(args, "reference")
        val value = args.str("value") ?: throw ToolException("Missing 'value'.")
        return result { sessions.editSession(args.str("session")).editResource(reference, value, args.str("config")) }
    }
}

private class ApkPatchBytes(sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.PATCH_BYTES,
        "Patch raw bytes of one entry of the APK being edited (a dex file, a native library, any entry) at an " +
            "offset, replacing the same number of bytes. Give hex as \"1f2003d5\" (ARM64 ret). expected_hex, when " +
            "given, must match the bytes currently there or nothing is patched — use it as a guard. Read the " +
            "current bytes with apk_read_bytes first. Patched dex headers get fresh checksums at build.",
        ObjectSchema()
            .string("entry", "Entry name inside the APK, such as \"classes.dex\" or \"lib/arm64-v8a/libfoo.so\".")
            .integer("offset", "First byte to replace, 0-based.")
            .string("hex", "Replacement bytes as hex, such as \"1f2003d5\".")
            .string("expected_hex", "Bytes expected at offset now, as hex; the patch refuses if they differ.", required = false)
            .string("session", "Edit session id from apk_edit_open; omit for the most recent.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) =
        "Patch ${args.str("entry") ?: "entry"} in APK at offset ${args.int("offset") ?: "…"}"

    override suspend fun execute(args: JsonObject): ToolResult {
        val entry = arg(args, "entry")
        val offset = args.int("offset") ?: throw ToolException("Missing 'offset'.")
        val hex = arg(args, "hex")
        return result {
            sessions.editSession(args.str("session")).patchBytes(entry, offset.toLong(), hex, args.str("expected_hex"))
        }
    }
}

private class ApkEditCheck(sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.EDIT_CHECK,
        "Validate the pending APK edits before building: re-encodes and re-parses the edited manifest, binary XML, " +
            "resource table and dex files, and reports problems. Run it before apk_build; apk_build refuses when " +
            "the check fails.",
        ObjectSchema()
            .string("session", "Edit session id from apk_edit_open; omit for the most recent.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Check APK edits"

    override suspend fun execute(args: JsonObject): ToolResult =
        result { sessions.editSession(args.str("session")).check() }
}

private class ApkBuild(private val ws: Workspace, sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.BUILD,
        "Build the edited APK: repack with the pending edits, align stored entries (native libraries page-aligned), " +
            "sign v1/v2/v3 with the Locus signing key, verify the signature, and re-open the result. Writes a new " +
            "APK in the workspace; the original is never overwritten and an existing output is refused. The " +
            "signature differs from the original, so the built APK installs only after uninstalling the original " +
            "(or beside it if the package name was changed).",
        ObjectSchema()
            .string("output", "Workspace path for the new APK, such as \"app-edited.apk\". Default: the source name with -edited before .apk.", required = false)
            .string("session", "Edit session id from apk_edit_open; omit for the most recent.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) = "Build signed APK ${args.str("output") ?: "(default name)"}"

    override suspend fun execute(args: JsonObject): ToolResult = result {
        val session = sessions.editSession(args.str("session"))
        val outputPath = args.str("output")?.takeIf { it.isNotBlank() }
            ?: session.displayPath.removeSuffix(".apk").removeSuffix(".APK") + "-edited.apk"
        if (!outputPath.endsWith(".apk", ignoreCase = true)) {
            throw ToolException("Output '$outputPath' should end in .apk.")
        }
        val output = ws.resolve(outputPath)
        // The signing key lives beside the workspace in app-private storage, never inside it.
        val keyDir = File(ws.base.parentFile ?: ws.base, ".locus-apk-signing")
        session.build(output, ws.relative(output), keyDir)
    }
}

private class ApkNativePatchInstructions(sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_PATCH_INSTRUCTIONS,
        "Assemble instructions (Keystone) and patch them into a native library of the APK being edited, at a " +
            "symbol name or virtual address, or a file offset. The assembled bytes replace exactly their own " +
            "length, or 'length' bytes padded with NOPs. expected_hex guards the bytes currently there. " +
            "Examples: \"mov w0, #1; ret\" (ARM64), \"mov r0, #1; bx lr\" (ARM), \"mov eax, 1; ret\" (x86_64). " +
            "Disassemble the spot first with apk_native_disassemble; the original APK is never changed.",
        ObjectSchema()
            .string("entry", "Native library entry, such as \"lib/arm64-v8a/libfoo.so\".")
            .string("address", "Symbol name or virtual address such as \"0x4a10\".", required = false)
            .string("offset", "File offset such as \"0x3a10\", instead of address.", required = false)
            .string("assembly", "Assembly text, statements separated by ';' or newlines.")
            .string("mode", "ARM32 only: arm, thumb or auto (default auto).", required = false)
            .integer("length", "Slot size in bytes when longer than the assembled code; the rest is NOP padding.")
            .string("expected_hex", "Bytes expected there now, as hex; the patch refuses if they differ.", required = false)
            .string("session", "Edit session id from apk_edit_open; omit for the most recent.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) =
        "Patch instructions in ${args.str("entry") ?: "…"}: \"${args.str("assembly") ?: "…"}\""

    override suspend fun execute(args: JsonObject): ToolResult {
        val entry = arg(args, "entry")
        val assembly = arg(args, "assembly")
        return result {
            sessions.editSession(args.str("session")).patchInstructions(
                entry, args.str("address"), args.str("offset"), assembly,
                args.str("mode"), args.int("length"), args.str("expected_hex"),
            )
        }
    }
}

private class ApkNativePatchString(sessions: ApkSessions) : ApkEditTool(sessions) {
    override val spec = ToolSpec(
        ApkTools.NATIVE_PATCH_STRING,
        "Patch a string in a native library of the APK being edited, in place. Give find (the exact current " +
            "string) or address (where it starts), and replace. The replacement must fit the original string's " +
            "slot including its NUL terminator; the rest is NUL-padded and nothing else in the library moves. " +
            "A longer replacement is refused. Find strings with apk_native_read_items kind=strings.",
        ObjectSchema()
            .string("entry", "Native library entry, such as \"lib/arm64-v8a/libfoo.so\".")
            .string("find", "Exact current string text.", required = false)
            .string("address", "Virtual address where the string starts, such as \"0x4a10\".", required = false)
            .string("replace", "Replacement text; must fit the original slot.")
            .integer("occurrence", "Which occurrence of find to patch, 1-based, when it occurs more than once.")
            .string("session", "Edit session id from apk_edit_open; omit for the most recent.", required = false)
            .build(),
    )

    override fun describe(args: JsonObject) =
        "Patch string in ${args.str("entry") ?: "…"}: \"${args.str("find") ?: args.str("address") ?: "…"}\" -> \"${args.str("replace") ?: "…"}\""

    override suspend fun execute(args: JsonObject): ToolResult {
        val entry = arg(args, "entry")
        val replace = args.str("replace") ?: throw ToolException("Missing 'replace'.")
        return result {
            sessions.editSession(args.str("session")).patchString(
                entry, args.str("find"), args.str("address"), replace, args.int("occurrence"),
            )
        }
    }
}
