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
 * The APK inspection tools (docs/design/apk-tools.md): read an Android app package (APK) from the
 * workspace — its manifest, entries, resources and dex code — without installing it. Phases 1 and 2
 * are read-only, so every tool is a [ToolRisk.READ] observation allowed by default. Found on
 * demand: they are in [dev.locus.core.agent.ToolDiscovery.DISCOVERY_ONLY].
 *
 * One [ApkSessions] is shared by the twelve tools: apk_open starts a session the others name, and
 * long results page through apk_continue instead of flooding the context.
 */
fun apkTools(ws: Workspace): List<Tool> {
    val sessions = ApkSessions()
    return listOf(
        ApkOpen(ws, sessions), ApkListAvailable(ws), ApkList(sessions), ApkSearch(sessions),
        ApkReadText(sessions), ApkReadBytes(sessions), ApkResourceRead(sessions),
        ApkDexOutlineClass(sessions), ApkDexXref(sessions), ApkResourceXref(sessions),
        ApkContinue(sessions), ApkClose(sessions),
    )
}

/** Open sessions and pending result pages, keyed by the ids handed to the model. */
internal class ApkSessions {
    private val sessions = LinkedHashMap<String, ApkSession>()
    private val pages = LinkedHashMap<String, List<String>>()
    private var nextSession = 1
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
            "apk_resource_read, apk_dex_outline_class, apk_dex_xref and apk_resource_xref on the session. " +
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
