package dev.locus.core.agent.tools.apk

import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.TableBlock
import com.reandroid.arsc.model.ResourceEntry
import com.reandroid.arsc.value.Entry
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** A user-facing APK problem: the message is the whole answer for the model. */
class ApkException(message: String) : Exception(message)

/** One file inside an APK, as the zip directory records it (sizes are the real, uncompressed ones). */
data class ApkEntryInfo(val name: String, val size: Long, val compressedSize: Long, val method: Int, val crc: Long) {
    val stored: Boolean get() = method == ZipEntry.STORED
}

/**
 * An open APK (docs/design/apk-tools.md). Entry listing and bytes come from [ZipFile], whose sizes
 * are exact; ARSCLib's own entry sources report compressed sizes and pad short reads, so ARSCLib is
 * used only for what it is good at: the binary manifest, the resource table and binary XML. The
 * resource table loads lazily, on first use, because parsing it is the expensive part.
 */
class ApkSession internal constructor(
    val id: String,
    /** The path as the agent named it, relative to the workspace. */
    val displayPath: String,
    private val file: File,
) {
    private val zip: ZipFile = try {
        ZipFile(file)
    } catch (e: Exception) {
        throw ApkException("'$displayPath' is not a readable APK (zip) file: ${e.message}")
    }

    val entries: List<ApkEntryInfo> = zip.entries().asSequence()
        .filter { !it.isDirectory }
        .map { ApkEntryInfo(it.name, it.size, it.compressedSize, it.method, it.crc) }
        .sortedBy { it.name }
        .toList()

    private var module: ApkModule? = null
    private var table: TableBlock? = null
    private var closed = false
    private var dexIndex: DexIndex? = null

    init {
        if (entries.none { it.name == ApkSession.MANIFEST }) {
            zip.close()
            throw ApkException("'$displayPath' has no AndroidManifest.xml, so it is not an APK. " +
                "It holds ${entries.size} file(s); use the file tools for plain zip archives.")
        }
    }

    internal fun checkOpen() {
        if (closed) throw ApkException("APK session $id is closed. Open the APK again with apk_open.")
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        runCatching { module?.close() }
        runCatching { zip.close() }
    }

    fun entry(name: String): ApkEntryInfo {
        checkOpen()
        return entries.firstOrNull { it.name == name }
            ?: throw ApkException("No entry '$name' in $displayPath. Use apk_list to see what is inside.")
    }

    /** The entry's bytes, refusing anything over [maxBytes] so a huge entry can't exhaust memory. */
    fun entryBytes(name: String, maxBytes: Long): ByteArray {
        val info = entry(name)
        if (info.size > maxBytes) {
            throw ApkException("Entry '$name' is ${info.size} bytes, over the $maxBytes-byte limit for this read. " +
                "Use apk_read_bytes with an offset and length to read part of it.")
        }
        val zipEntry = zip.getEntry(name) ?: throw ApkException("No entry '$name' in $displayPath.")
        return try {
            zip.getInputStream(zipEntry).use { it.readBytes() }
        } catch (e: Exception) {
            throw ApkException("Could not read entry '$name': ${e.message}")
        }
    }

    @Synchronized
    internal fun module(): ApkModule {
        checkOpen()
        return module ?: try {
            ApkModule.loadApkFile(file).also { module = it }
        } catch (e: Exception) {
            throw ApkException("Could not parse $displayPath as an APK: ${e.message}")
        }
    }

    /** The resource table, parsed on first use; null when the APK has no resources.arsc. */
    @Synchronized
    fun tableOrNull(): TableBlock? {
        checkOpen()
        if (entries.none { it.name == ApkSession.RESOURCES }) return null
        return table ?: try {
            module().tableBlock.also { table = it }
        } catch (e: Exception) {
            throw ApkException("Could not parse resources.arsc in $displayPath: ${e.message}")
        }
    }

    internal fun table(): TableBlock = tableOrNull()
        ?: throw ApkException("$displayPath has no resources.arsc, so it has no resource table to read.")

    /** The dex cross-reference index, built once on first use and reused by the phase 2 tools. */
    @Synchronized
    internal fun dexIndex(): DexIndex {
        checkOpen()
        return dexIndex ?: DexIndex.build(this).also { dexIndex = it }
    }

    /** The manifest and package summary shown when the APK is opened. */
    fun summary(): List<String> {
        checkOpen()
        val lines = mutableListOf<String>()
        lines += "APK $displayPath (${file.length()} bytes, ${entries.size} entries) — session $id"
        val manifest = try {
            module().androidManifest
        } catch (e: Exception) {
            lines += "AndroidManifest.xml could not be parsed: ${e.message}"
            null
        }
        if (manifest != null) {
            // Loading the table first lets references (label, icon) decode to @type/name.
            runCatching { tableOrNull() }
            manifest.packageName?.let { lines += "package: $it" }
            manifest.applicationLabelString?.let { lines += "label: $it" }
                ?: manifest.applicationLabelReference?.let { ref ->
                    resolveString(ref)?.let { lines += "label: $it" }
                }
            val version = listOfNotNull(
                manifest.versionName?.let { "versionName $it" },
                manifest.versionCode?.let { "versionCode $it" },
            ).joinToString(", ")
            if (version.isNotEmpty()) lines += "version: $version"
            val sdk = listOfNotNull(
                manifest.minSdkVersion?.let { "minSdk $it" },
                manifest.targetSdkVersion?.let { "targetSdk $it" },
                manifest.compileSdkVersion?.let { "compileSdk $it" },
            ).joinToString(", ")
            if (sdk.isNotEmpty()) lines += "sdk: $sdk"
            if (manifest.isSplit) lines += "split: ${manifest.split ?: "(unnamed)"} (one part of a split APK set)"
            manifest.applicationClassName?.let { lines += "application class: $it" }
            manifest.mainActivityClassName?.let { lines += "main activity: $it" }
            if (manifest.isDebuggable) lines += "debuggable: true"
            val permissions = runCatching { manifest.usesPermissions }.getOrDefault(emptyList())
            if (permissions.isNotEmpty()) {
                lines += "permissions (${permissions.size}):"
                permissions.sorted().forEach { lines += "  $it" }
            }
            val activities = runCatching { manifest.listApplicationElementsByTag("activity").size }.getOrNull()
            val services = runCatching { manifest.listApplicationElementsByTag("service").size }.getOrNull()
            val receivers = runCatching { manifest.listApplicationElementsByTag("receiver").size }.getOrNull()
            val providers = runCatching { manifest.listApplicationElementsByTag("provider").size }.getOrNull()
            val components = listOfNotNull(
                activities?.let { "$it activities" }, services?.let { "$it services" },
                receivers?.let { "$it receivers" }, providers?.let { "$it providers" },
            ).joinToString(", ")
            if (components.isNotEmpty()) lines += "components: $components"
        }
        val dex = entries.filter { ApkSession.DEX_NAME.matches(it.name) }
        if (dex.isNotEmpty()) lines += "dex files: " + dex.joinToString(", ") { "${it.name} (${it.size} bytes)" }
        val native = entries.filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
        if (native.isNotEmpty()) {
            val abis = native.mapNotNull { it.name.split('/').getOrNull(1) }.distinct().sorted()
            lines += "native libraries: ${native.size} (${abis.joinToString(", ")})"
        }
        if (entries.any { it.name == ApkSession.RESOURCES }) lines += "resources: resources.arsc present (apk_resource_read reads it)"
        lines += "Next: apk_list for entries, apk_search to search, apk_read_text AndroidManifest.xml for the full manifest."
        return lines
    }

    private fun resolveString(resourceId: Int): String? = runCatching {
        val resource = tableOrNull()?.getResource(resourceId) ?: return null
        resource.any()?.valueAsString ?: resource.get()?.valueAsString
    }.getOrNull()

    /** Entry lines, optionally narrowed by a name [prefix] and/or a case-insensitive [contains]. */
    fun list(prefix: String?, contains: String?): List<String> {
        checkOpen()
        val matched = entries.filter { e ->
            (prefix.isNullOrEmpty() || e.name.startsWith(prefix)) &&
                (contains.isNullOrEmpty() || e.name.contains(contains, ignoreCase = true))
        }
        if (matched.isEmpty()) {
            return listOf("No entries in $displayPath match" +
                listOfNotNull(prefix?.let { "prefix '$it'" }, contains?.let { "containing '$it'" })
                    .joinToString(" and ").let { if (it.isEmpty()) "." else " $it." })
        }
        val lines = mutableListOf("${matched.size} of ${entries.size} entries in $displayPath (name, size, stored/deflated):")
        matched.forEach { e ->
            lines += "${e.name}  ${e.size}" + if (e.stored) "  stored" else "  deflated (${e.compressedSize} compressed)"
        }
        return lines
    }

    /**
     * Searches the APK. [scope] is one of all, names, text, resources, dex. At most [maxResults]
     * hits are returned; when more exist the last line says so and how to narrow the search.
     */
    fun search(query: String, scope: String, maxResults: Int): List<String> {
        checkOpen()
        if (query.isBlank()) throw ApkException("Give a non-empty search query.")
        val lines = mutableListOf<String>()
        var hits = 0
        var truncated = false
        fun section(title: String, found: List<String>) {
            if (found.isEmpty()) return
            val room = maxResults - hits
            if (room <= 0) { truncated = true; return }
            lines += title
            lines += found.take(room)
            hits += minOf(room, found.size)
            if (found.size > room) truncated = true
        }
        if (scope == "all" || scope == "names") {
            section("Entry names:", entries.filter { it.name.contains(query, ignoreCase = true) }
                .map { "  ${it.name}  ${it.size} bytes" })
        }
        if (scope == "all" || scope == "text") section("Text entries:", searchText(query))
        if (scope == "all" || scope == "resources") section("Resources:", searchResources(query))
        if (scope == "all" || scope == "dex") section("Dex strings:", searchDex(query))
        if (hits == 0) {
            return listOf("No matches for '$query' in $displayPath (scope: $scope).")
        }
        lines.add(0, "$hits match(es) for '$query' in $displayPath (scope: $scope):")
        if (truncated) lines += "… stopped at $maxResults matches. Narrow the query or raise max_results (up to ${ApkSession.MAX_SEARCH_RESULTS})."
        return lines
    }

    // Each search section collects at most ApkSession.MAX_SEARCH_RESULTS + 1 lines, so a query that matches
    // everything cannot build an unbounded list; the caller applies the requested cap.
    private fun searchText(query: String): List<String> {
        val found = mutableListOf<String>()
        for (e in entries) {
            if (found.size > ApkSession.MAX_SEARCH_RESULTS) break
            if (e.size == 0L || e.size > ApkSession.MAX_TEXT_SEARCH_BYTES) continue
            if (e.name == ApkSession.MANIFEST || e.name == ApkSession.RESOURCES || ApkSession.DEX_NAME.matches(e.name)) continue
            if (e.name.startsWith("res/") && e.name.endsWith(".xml")) continue // binary XML; resources scope covers values
            val bytes = runCatching { entryBytes(e.name, ApkSession.MAX_TEXT_SEARCH_BYTES) }.getOrNull() ?: continue
            if (bytes.take(8192).any { it == 0.toByte() }) continue // binary
            var inFile = 0
            for ((index, line) in String(bytes, Charsets.UTF_8).lineSequence().withIndex()) {
                if (!line.contains(query, ignoreCase = true)) continue
                found += "  ${e.name}:${index + 1}: ${line.trim().take(300)}"
                if (++inFile >= ApkSession.MAX_HITS_PER_FILE || found.size > ApkSession.MAX_SEARCH_RESULTS) break
            }
        }
        return found
    }

    private fun searchResources(query: String): List<String> {
        val table = tableOrNull() ?: return emptyList()
        val found = mutableListOf<String>()
        for (pkg in table.listPackages()) {
            val resources = pkg.resources
            while (resources.hasNext() && found.size <= ApkSession.MAX_SEARCH_RESULTS) {
                val resource = resources.next()
                // Some entries (framework entries, unnamed ids) have no name or type; skip those.
                val resName = resource.name ?: continue
                val resType = resource.type ?: continue
                val nameHit = resName.contains(query, ignoreCase = true) ||
                    resType.contains(query, ignoreCase = true)
                var valueHit: String? = null
                if (!nameHit && resType == "string") {
                    val values = resource.stringValues
                    while (values.hasNext()) {
                        val value = values.next()
                        if (value.contains(query, ignoreCase = true)) { valueHit = value; break }
                    }
                }
                if (!nameHit && valueHit == null) continue
                val shown = valueHit?.let { " = \"${it.take(200)}\"" } ?: ""
                found += "  @${resource.type}/${resource.name} (${ApkSession.hexId(resource.resourceId)})$shown"
            }
        }
        return found
    }

    private fun searchDex(query: String): List<String> {
        val found = mutableListOf<String>()
        for (e in entries.filter { ApkSession.DEX_NAME.matches(it.name) }) {
            if (found.size > ApkSession.MAX_SEARCH_RESULTS) break
            if (e.size > ApkSession.MAX_DEX_BYTES) {
                found += "  ${e.name}: skipped, ${e.size} bytes is over the ${ApkSession.MAX_DEX_BYTES}-byte dex limit"
                continue
            }
            val dex = try {
                DexBackedDexFile(Opcodes.getDefault(), entryBytes(e.name, ApkSession.MAX_DEX_BYTES))
            } catch (ex: Exception) {
                found += "  ${e.name}: could not be parsed as dex (${ex.message})"
                continue
            }
            for (ref in dex.stringReferences) {
                if (found.size > ApkSession.MAX_SEARCH_RESULTS) break
                val value = ref.string
                if (value.contains(query, ignoreCase = true)) found += "  ${e.name}: \"${value.take(300)}\""
            }
        }
        return found
    }

    /**
     * One entry as text. Binary XML (the manifest and compiled res XML files) is decoded to readable
     * XML; plain text is returned as UTF-8. Binary entries are refused with a pointer to
     * apk_read_bytes instead of returning garbage.
     */
    fun readText(name: String): List<String> {
        val info = entry(name)
        val head = entryBytes(name, ApkSession.MAX_TEXT_BYTES)
        if (ApkSession.isBinaryXml(head)) {
            // The table must be loaded or attribute references cannot decode.
            runCatching { tableOrNull() }
            val xml = try {
                module().loadResXmlDocument(name).serializeToXml()
            } catch (e: Exception) {
                throw ApkException("Entry '$name' looks like binary XML but could not be decoded: ${e.message}")
            }
            return listOf("$name (binary XML, decoded):") + xml.lines()
        }
        if (head.take(8192).any { it == 0.toByte() }) {
            throw ApkException("Entry '$name' (${info.size} bytes) is binary, not text. Use apk_read_bytes to read it as hex.")
        }
        val text = String(head, Charsets.UTF_8)
        return listOf("$name (${info.size} bytes):") + text.lines()
    }

    /** A hex dump of [length] bytes of [name] starting at [offset], 16 bytes per line. */
    fun readBytes(name: String, offset: Long, length: Int): List<String> {
        val info = entry(name)
        if (offset < 0) throw ApkException("offset must be 0 or more, not $offset.")
        if (length <= 0) throw ApkException("length must be more than 0, not $length.")
        if (length > ApkSession.MAX_HEX_BYTES) throw ApkException("length is at most ${ApkSession.MAX_HEX_BYTES} bytes per read, not $length. Page through with offset.")
        if (offset >= info.size && info.size > 0) {
            throw ApkException("offset $offset is past the end of '$name' (${info.size} bytes).")
        }
        // Stream to the range instead of loading the whole entry: native libraries can be tens of MB.
        val zipEntry = zip.getEntry(name) ?: throw ApkException("No entry '$name' in $displayPath.")
        val bytes = try {
            zip.getInputStream(zipEntry).use { input ->
                var skipped = 0L
                while (skipped < offset) {
                    val n = input.skip(offset - skipped)
                    if (n <= 0) break
                    skipped += n
                }
                val buffer = ByteArray(length)
                var read = 0
                while (read < length) {
                    val n = input.read(buffer, read, length - read)
                    if (n < 0) break
                    read += n
                }
                buffer.copyOf(read)
            }
        } catch (e: Exception) {
            throw ApkException("Could not read entry '$name': ${e.message}")
        }
        val from = offset.toInt()
        val to = from + bytes.size
        val lines = mutableListOf("$name bytes $from..${to - 1} of ${info.size}:")
        var at = 0
        while (at < bytes.size) {
            val row = bytes.copyOfRange(at, minOf(at + 16, bytes.size))
            val hex = row.joinToString(" ") { "%02x".format(it) }.padEnd(47)
            val ascii = row.map { if (it in 32..126) it.toInt().toChar() else '.' }.joinToString("")
            lines += "%08x  %s  |%s|".format(from + at, hex, ascii)
            at += 16
        }
        if (to < info.size) lines += "… ${info.size - to} more bytes; continue with offset $to."
        return lines
    }

    /**
     * One resource by reference (`@string/app_name`, `@dev.locus:string/app_name`, `string/app_name`)
     * or by id (`0x7f0f0114`). Every configuration's value is shown.
     */
    /** One resource by reference or hex id, as [resourceRead] accepts; shared with apk_resource_xref. */
    internal fun resolveResource(reference: String): ResourceEntry {
        checkOpen()
        val table = table()
        val ref = reference.trim()
        if (ref.isEmpty()) throw ApkException("Give a resource reference such as @string/app_name or an id such as 0x7f0f0114.")
        return when {
            ref.startsWith("0x", ignoreCase = true) -> {
                val id = ref.substring(2).toIntOrNull(16)
                    ?: throw ApkException("'$reference' is not a valid hex resource id.")
                table.getResource(id) ?: throw ApkException("No resource with id $ref in $displayPath.")
            }
            else -> {
                val body = ref.removePrefix("@")
                val pkg = body.substringBefore(':', "").ifEmpty { null }
                val typeAndName = if (pkg == null) body else body.substringAfter(':')
                val type = typeAndName.substringBefore('/', "")
                val name = typeAndName.substringAfter('/', "")
                if (type.isEmpty() || name.isEmpty()) {
                    throw ApkException("'$reference' is not a resource reference. Use @type/name (such as @string/app_name) or a hex id (0x7f0f0114).")
                }
                val found = if (pkg != null) {
                    table.getResource(pkg, type, name)
                } else {
                    // No package named: the app's own package first, then any package that has it.
                    val packages = table.listPackages().toList()
                    packages.firstNotNullOfOrNull { it.getResource(type, name) }
                }
                found ?: throw ApkException("No resource @$type/$name in $displayPath. Use apk_search with scope resources to find resource names.")
            }
        }
    }

    fun resourceRead(reference: String): List<String> {
        val resource = resolveResource(reference)
        val lines = mutableListOf<String>()
        lines += "@${resource.packageName}:${resource.type}/${resource.name} (${ApkSession.hexId(resource.resourceId)})"
        val configs = resource.iterator()
        var shown = 0
        while (configs.hasNext()) {
            val entry = configs.next()
            if (!entry.isDefined) continue
            shown++
            lines += "  [${configName(entry)}] ${describeValue(entry)}"
        }
        if (shown == 0) lines += "  (declared but not defined in any configuration)"
        return lines
    }

    internal fun configName(entry: Entry): String =
        runCatching { entry.resConfig.toString() }.getOrNull()
            ?.trim('[', ']')?.ifEmpty { "default" } ?: "default"

    private fun describeValue(entry: Entry): String {
        if (entry.isComplex) {
            val kind = runCatching {
                val map = entry.resTableMapEntry
                when {
                    map == null -> "complex"
                    map.isStyle -> "style"
                    map.isArray -> "array"
                    map.isPlural -> "plurals"
                    map.isAttr -> "attr"
                    else -> "complex"
                }
            }.getOrDefault("complex")
            val json = runCatching { entry.toJson().toString() }.getOrNull()
            return if (json != null) "$kind: ${json.take(1000)}" else kind
        }
        val decoded = runCatching { entry.resValue?.decodeValue() }.getOrNull()
        val type = runCatching { entry.valueType?.name?.lowercase() }.getOrNull()
        val value = decoded ?: entry.valueAsString ?: "(no value)"
        return if (type != null) "$type: $value" else value
    }

    companion object {
        const val MANIFEST = "AndroidManifest.xml"
        const val RESOURCES = "resources.arsc"
        const val MAX_SEARCH_RESULTS = 1000
        const val MAX_TEXT_BYTES = 4L * 1024 * 1024
        const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
        const val MAX_HEX_BYTES = 8192
        private const val MAX_TEXT_SEARCH_BYTES = 2L * 1024 * 1024
        internal const val MAX_DEX_BYTES = 64L * 1024 * 1024
        private const val MAX_HITS_PER_FILE = 20
        internal val DEX_NAME = Regex("classes\\d*\\.dex")

        /** Binary XML starts with a RES_XML_TYPE chunk: type 0x0003, little-endian. */
        fun isBinaryXml(bytes: ByteArray): Boolean =
            bytes.size >= 2 && bytes[0] == 0x03.toByte() && bytes[1] == 0x00.toByte()

        fun hexId(id: Int): String = "0x%08x".format(id)
    }
}
