package dev.locus.core.agent.tools.apk

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.ReferenceType
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.value.AnnotationEncodedValue
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.BooleanEncodedValue
import com.android.tools.smali.dexlib2.iface.value.ByteEncodedValue
import com.android.tools.smali.dexlib2.iface.value.CharEncodedValue
import com.android.tools.smali.dexlib2.iface.value.DoubleEncodedValue
import com.android.tools.smali.dexlib2.iface.value.EncodedValue
import com.android.tools.smali.dexlib2.iface.value.EnumEncodedValue
import com.android.tools.smali.dexlib2.iface.value.FieldEncodedValue
import com.android.tools.smali.dexlib2.iface.value.FloatEncodedValue
import com.android.tools.smali.dexlib2.iface.value.IntEncodedValue
import com.android.tools.smali.dexlib2.iface.value.LongEncodedValue
import com.android.tools.smali.dexlib2.iface.value.MethodEncodedValue
import com.android.tools.smali.dexlib2.iface.value.NullEncodedValue
import com.android.tools.smali.dexlib2.iface.value.ShortEncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.android.tools.smali.dexlib2.iface.value.TypeEncodedValue
import com.reandroid.arsc.value.ValueType

/**
 * Phase 2 analysis (docs/design/apk-tools.md): dex class outlines, dex cross-references and
 * resource cross-references over an open [ApkSession]. The dex index is built once per session,
 * lazily, and reused: every class definition plus who references each method, field, type, string
 * and integer constant. Sites are aggregated per referring method, so a hot string used fifty
 * times in one method is one line with a count, not fifty lines.
 */

/** One aggregated reference site: [where] references the target [count] times, as [kinds]. */
internal class RefSite(val where: String) {
    var count = 0
    val kinds = LinkedHashSet<String>()
}

internal class DexIndex private constructor() {
    /** Class descriptor to its definition and the dex file holding it. */
    val classes = LinkedHashMap<String, Pair<String, ClassDef>>()
    val methodRefs = HashMap<String, LinkedHashMap<String, RefSite>>()
    val fieldRefs = HashMap<String, LinkedHashMap<String, RefSite>>()
    val typeRefs = HashMap<String, LinkedHashMap<String, RefSite>>()
    val stringRefs = HashMap<String, LinkedHashMap<String, RefSite>>()
    val constInts = HashMap<Int, LinkedHashMap<String, RefSite>>()
    /** Integer field initial values (R-class resource ids live here): value to "class->field" sites. */
    val fieldInitialInts = HashMap<Int, MutableList<String>>()
    val subclasses = HashMap<String, MutableList<String>>()
    val notes = mutableListOf<String>()
    var methodCount = 0
    var instructionCount = 0L

    private val opcodeNames = HashMap<Opcode, String>()

    private fun opcodeName(opcode: Opcode): String =
        opcodeNames.getOrPut(opcode) { opcode.name.lowercase().replace('_', '-') }

    private fun add(map: HashMap<String, LinkedHashMap<String, RefSite>>, key: String, where: String, kind: String) {
        val site = map.getOrPut(key) { LinkedHashMap() }.getOrPut(where) { RefSite(where) }
        site.count++
        site.kinds += kind
    }

    private fun addConst(value: Int, where: String, kind: String) {
        val site = constInts.getOrPut(value) { LinkedHashMap() }.getOrPut(where) { RefSite(where) }
        site.count++
        site.kinds += kind
    }

    companion object {
        fun build(session: ApkSession): DexIndex {
            val index = DexIndex()
            val dexEntries = session.entries.filter { ApkSession.DEX_NAME.matches(it.name) }
            if (dexEntries.isEmpty()) {
                throw ApkException("${session.displayPath} has no classes*.dex, so there is no dex code to analyse.")
            }
            for (entry in dexEntries) {
                if (entry.size > ApkSession.MAX_DEX_BYTES) {
                    index.notes += "${entry.name}: skipped, ${entry.size} bytes is over the ${ApkSession.MAX_DEX_BYTES}-byte dex limit"
                    continue
                }
                val dex = try {
                    DexBackedDexFile(Opcodes.getDefault(), session.entryBytes(entry.name, ApkSession.MAX_DEX_BYTES))
                } catch (e: Exception) {
                    index.notes += "${entry.name}: could not be parsed as dex (${e.message})"
                    continue
                }
                for (classDef in dex.classes) index.indexClass(entry.name, classDef)
            }
            if (index.classes.isEmpty()) {
                throw ApkException(
                    "No dex classes could be read in ${session.displayPath}." +
                        if (index.notes.isEmpty()) "" else " " + index.notes.joinToString("; "),
                )
            }
            return index
        }
    }

    private fun indexClass(dexName: String, classDef: ClassDef) {
        classes.putIfAbsent(classDef.type, dexName to classDef)
        val where = classDef.type
        classDef.superclass?.let {
            add(typeRefs, it, where, "superclass")
            subclasses.getOrPut(it) { mutableListOf() } += classDef.type
        }
        classDef.interfaces.forEach { add(typeRefs, it, where, "interface") }
        indexAnnotations(classDef.annotations, where)
        for (field in classDef.fields) {
            val fieldWhere = "${classDef.type}->${field.name}:${field.type}"
            add(typeRefs, field.type, fieldWhere, "field type")
            indexAnnotations(field.annotations, fieldWhere)
            indexEncoded(field.initialValue, fieldWhere)
            (field.initialValue as? IntEncodedValue)?.let {
                fieldInitialInts.getOrPut(it.value) { mutableListOf() } += fieldWhere
            }
        }
        for (method in classDef.methods) {
            methodCount++
            val methodWhere = methodKey(method)
            add(typeRefs, method.returnType, methodWhere, "return type")
            method.parameterTypes.forEach { add(typeRefs, it.toString(), methodWhere, "parameter type") }
            indexAnnotations(method.annotations, methodWhere)
            val implementation = method.implementation ?: continue
            for (instruction in implementation.instructions) {
                instructionCount++
                val opcode = opcodeName(instruction.opcode)
                if (instruction is ReferenceInstruction) {
                    when (instruction.referenceType) {
                        ReferenceType.METHOD ->
                            (instruction.reference as? MethodReference)?.let { add(methodRefs, methodKey(it), methodWhere, opcode) }
                        ReferenceType.FIELD ->
                            (instruction.reference as? FieldReference)?.let { add(fieldRefs, fieldKey(it), methodWhere, opcode) }
                        ReferenceType.TYPE ->
                            (instruction.reference as? TypeReference)?.let { add(typeRefs, it.type, methodWhere, opcode) }
                        ReferenceType.STRING ->
                            (instruction.reference as? StringReference)?.let { add(stringRefs, it.string, methodWhere, opcode) }
                    }
                }
                if (instruction is NarrowLiteralInstruction) {
                    addConst(instruction.narrowLiteral, methodWhere, opcode)
                }
            }
        }
    }

    private fun indexAnnotations(annotations: Set<Annotation>, where: String) {
        for (annotation in annotations) {
            add(typeRefs, annotation.type, where, "annotation")
            for (element in annotation.elements) indexEncoded(element.value, where)
        }
    }

    private fun indexEncoded(value: EncodedValue?, where: String) {
        when (value) {
            null, is NullEncodedValue -> Unit
            is TypeEncodedValue -> add(typeRefs, value.value, where, "annotation value")
            is StringEncodedValue -> add(stringRefs, value.value, where, "annotation value")
            is EnumEncodedValue -> add(fieldRefs, fieldKey(value.value), where, "annotation value")
            is FieldEncodedValue -> add(fieldRefs, fieldKey(value.value), where, "annotation value")
            is MethodEncodedValue -> add(methodRefs, methodKey(value.value), where, "annotation value")
            is ArrayEncodedValue -> value.value.forEach { indexEncoded(it, where) }
            is AnnotationEncodedValue -> {
                add(typeRefs, value.type, where, "annotation value")
                value.elements.forEach { indexEncoded(it.value, where) }
            }
            else -> Unit
        }
    }
}

internal fun methodKey(ref: MethodReference): String =
    "${ref.definingClass}->${ref.name}(${ref.parameterTypes.joinToString("")})${ref.returnType}"

internal fun fieldKey(ref: FieldReference): String = "${ref.definingClass}->${ref.name}:${ref.type}"

/** `Lcom/example/Foo$Bar;` to `com.example.Foo$Bar`; primitives and arrays get readable names. */
internal fun typeName(descriptor: String): String = when {
    descriptor.startsWith("[") -> typeName(descriptor.substring(1)) + "[]"
    descriptor.length == 1 -> when (descriptor) {
        "V" -> "void"; "Z" -> "boolean"; "B" -> "byte"; "C" -> "char"; "S" -> "short"
        "I" -> "int"; "J" -> "long"; "F" -> "float"; "D" -> "double"
        else -> descriptor
    }
    descriptor.startsWith("L") && descriptor.endsWith(";") ->
        descriptor.substring(1, descriptor.length - 1).replace('/', '.')
    else -> descriptor
}

/** A class name as the model might write it (dotted, descriptor, or slashed) to a descriptor. */
internal fun classDescriptor(name: String): String {
    val trimmed = name.trim()
    return when {
        trimmed.startsWith("L") && trimmed.endsWith(";") -> trimmed
        trimmed.contains('/') -> "L${trimmed.trim('/')};"
        else -> "L${trimmed.replace('.', '/')};"
    }
}

private fun flagsForClass(flags: Int): String =
    AccessFlags.formatAccessFlagsForClass(flags).ifEmpty { "(package-private)" }

private fun encodedText(value: EncodedValue?): String? = when (value) {
    null -> null
    is IntEncodedValue -> value.value.toString()
    is LongEncodedValue -> value.value.toString() + "L"
    is ShortEncodedValue -> value.value.toString()
    is ByteEncodedValue -> value.value.toString()
    is CharEncodedValue -> "'${value.value}'"
    is BooleanEncodedValue -> value.value.toString()
    is FloatEncodedValue -> value.value.toString() + "f"
    is DoubleEncodedValue -> value.value.toString()
    is StringEncodedValue -> "\"${value.value.take(120)}\""
    is TypeEncodedValue -> typeName(value.value) + ".class"
    is EnumEncodedValue -> fieldKey(value.value)
    is FieldEncodedValue -> fieldKey(value.value)
    is NullEncodedValue -> "null"
    else -> "(constant)"
}

/** apk_dex_outline_class: one class's shape, or candidates when the name is partial or ambiguous. */
internal fun ApkSession.dexOutlineClass(query: String): List<String> {
    checkOpen()
    if (query.isBlank()) throw ApkException("Give a class name, such as com.example.MainActivity or a simple name such as MainActivity.")
    val index = dexIndex()
    val exact = classDescriptor(query)
    val found = index.classes[exact]
    if (found == null) {
        // Partial or simple name: match the simple name first, then any substring of the dotted name.
        val needle = query.trim().lowercase()
        val simple = index.classes.keys.filter {
            typeName(it).substringAfterLast('.').substringAfterLast('$').lowercase() == needle
        }
        val candidates = (if (simple.isNotEmpty()) simple else index.classes.keys.filter {
            typeName(it).lowercase().contains(needle)
        }).sorted()
        if (candidates.isEmpty()) {
            throw ApkException(
                "No class matching '$query' in $displayPath (${index.classes.size} classes). " +
                    "It may be a framework or library class that is referenced but not defined here; " +
                    "apk_dex_xref still shows who references it. Use apk_search scope dex to find class names.",
            )
        }
        if (candidates.size > 1) {
            val lines = mutableListOf("${candidates.size} classes match '$query' in $displayPath; outline one by its full name:")
            candidates.take(MAX_CANDIDATES).forEach { lines += "  ${typeName(it)}  ($it)" }
            if (candidates.size > MAX_CANDIDATES) lines += "… and ${candidates.size - MAX_CANDIDATES} more; give more of the name."
            return lines
        }
        return outline(index, candidates.single())
    }
    return outline(index, exact)
}

private fun ApkSession.outline(index: DexIndex, descriptor: String): List<String> {
    val (dexName, classDef) = index.classes.getValue(descriptor)
    val lines = mutableListOf<String>()
    lines += "${typeName(descriptor)}  ($descriptor)"
    lines += "defined in $dexName; ${flagsForClass(classDef.accessFlags)}"
    classDef.superclass?.let { lines += "extends ${typeName(it)}  ($it)" }
    if (classDef.interfaces.isNotEmpty()) {
        lines += "implements " + classDef.interfaces.joinToString(", ") { typeName(it) }
    }
    classDef.sourceFile?.let { lines += "source file: $it" }
    if (classDef.annotations.isNotEmpty()) {
        lines += "annotations: " + classDef.annotations.joinToString(", ") { "@" + typeName(it.type) }
    }
    val staticFields = classDef.staticFields.toList()
    val instanceFields = classDef.instanceFields.toList()
    if (staticFields.isNotEmpty() || instanceFields.isNotEmpty()) {
        lines += "fields (${staticFields.size} static, ${instanceFields.size} instance):"
        for (field in staticFields + instanceFields) lines += "  " + fieldLine(field)
    }
    val direct = classDef.directMethods.toList()
    val virtual = classDef.virtualMethods.toList()
    if (direct.isNotEmpty() || virtual.isNotEmpty()) {
        lines += "methods (${direct.size} direct, ${virtual.size} virtual):"
        for (method in direct + virtual) lines += "  " + methodLine(method)
    }
    val inner = index.classes.keys.filter { it.startsWith(descriptor.removeSuffix(";") + "$") }.sorted()
    if (inner.isNotEmpty()) {
        lines += "inner classes (${inner.size}): " +
            inner.take(MAX_CANDIDATES).joinToString(", ") { typeName(it) } +
            if (inner.size > MAX_CANDIDATES) ", …" else ""
    }
    val subs = index.subclasses[descriptor].orEmpty().sorted()
    if (subs.isNotEmpty()) {
        lines += "direct subclasses in this APK (${subs.size}): " +
            subs.take(MAX_CANDIDATES).joinToString(", ") { typeName(it) } +
            if (subs.size > MAX_CANDIDATES) ", …" else ""
    }
    lines += "Next: apk_dex_xref for who references this class, its methods or its fields."
    return lines
}

private fun fieldLine(field: Field): String {
    val flags = AccessFlags.formatAccessFlagsForField(field.accessFlags)
    val initial = encodedText(field.initialValue)?.let { " = $it" } ?: ""
    return listOf(flags, typeName(field.type), field.name).filter { it.isNotEmpty() }.joinToString(" ") + initial
}

private fun methodLine(method: Method): String {
    val flags = AccessFlags.formatAccessFlagsForMethod(method.accessFlags)
    val params = method.parameterTypes.joinToString(", ") { typeName(it.toString()) }
    val body = method.implementation?.let { impl ->
        val count = impl.instructions.count()
        "  [$count instruction(s), ${impl.registerCount} register(s)]"
    } ?: ""
    return listOf(flags, typeName(method.returnType), "${method.name}($params)")
        .filter { it.isNotEmpty() }.joinToString(" ") + body
}

/**
 * apk_dex_xref: who references a class, method, field or string. [kind] is auto, class, method,
 * field or string. Targets: `com.example.Foo`, `Lcom/example/Foo;`, `com.example.Foo#bar`,
 * `Lcom/example/Foo;->bar(I)V`, `Lcom/example/Foo;->count:I`, `string:exact text` or `"exact text"`.
 */
internal fun ApkSession.dexXref(target: String, kind: String, maxResults: Int): List<String> {
    checkOpen()
    val trimmed = target.trim()
    if (trimmed.isEmpty()) throw ApkException("Give a target: a class, Class#member, a descriptor, or string:exact text.")
    val index = dexIndex()
    val lines = mutableListOf<String>()
    var shown = 0
    var truncated = false

    fun section(title: String, sites: Collection<RefSite>?) {
        val sorted = sites.orEmpty().sortedWith(compareByDescending<RefSite> { it.count }.thenBy { it.where })
        val total = sorted.sumOf { it.count }
        lines += "$title — ${sorted.size} referring site(s), $total reference(s):"
        if (sorted.isEmpty()) {
            lines += "  (none in this APK's dex code)"
            return
        }
        val room = maxResults - shown
        if (room <= 0) { truncated = true; return }
        for (site in sorted.take(room)) {
            lines += "  ${site.where}  [${site.kinds.joinToString(", ")}]" +
                if (site.count > 1) " x${site.count}" else ""
        }
        shown += minOf(room, sorted.size)
        if (sorted.size > room) truncated = true
    }

    val stringTarget = when {
        trimmed.startsWith("string:") -> trimmed.removePrefix("string:")
        trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"") ->
            trimmed.substring(1, trimmed.length - 1)
        else -> null
    }
    if (kind == "string" || (kind == "auto" && stringTarget != null)) {
        val needle = stringTarget ?: trimmed
        val sites = index.stringRefs[needle]?.values
        if (sites.isNullOrEmpty()) {
            val containing = index.stringRefs.keys.filter { it.contains(needle, ignoreCase = true) }.sorted()
            if (containing.isEmpty()) {
                return listOf("No dex string exactly matching \"$needle\" in $displayPath, and none containing it. " +
                    "apk_search scope dex searches substrings.")
            }
            lines += "No dex string exactly matching \"$needle\" in $displayPath. Strings containing it (${containing.size}):"
            containing.take(MAX_CANDIDATES).forEach { lines += "  \"$it\"" }
            if (containing.size > MAX_CANDIDATES) lines += "… and ${containing.size - MAX_CANDIDATES} more."
            lines += "Re-run with string:<exact text> for the cross-references."
            return lines
        }
        lines += "String \"$needle\" in $displayPath:"
        section("Used by", sites)
        return finishXref(lines, truncated, maxResults)
    }

    // Split Class#member and descriptor forms.
    val hashAt = trimmed.indexOf('#')
    val arrowAt = trimmed.indexOf("->")
    val classPart: String
    val memberPart: String?
    when {
        arrowAt >= 0 -> { classPart = trimmed.substring(0, arrowAt); memberPart = trimmed.substring(arrowAt + 2) }
        hashAt >= 0 -> { classPart = trimmed.substring(0, hashAt); memberPart = trimmed.substring(hashAt + 1) }
        else -> { classPart = trimmed; memberPart = null }
    }
    if (classPart.isBlank()) throw ApkException("'$target' has no class part. Use com.example.Foo#bar or Lcom/example/Foo;->bar(I)V.")
    val descriptor = classDescriptor(classPart)
    val defined = index.classes[descriptor]
    lines += "${typeName(descriptor)}  ($descriptor)" +
        if (defined != null) " — defined in ${defined.first}" else " — not defined in this APK (framework or library class)"

    if (memberPart.isNullOrBlank()) {
        if (kind == "method" || kind == "field") {
            throw ApkException("Give the member too, such as ${typeName(descriptor)}#name, or use kind class.")
        }
        section("Class referenced by", index.typeRefs[descriptor]?.values)
        val subs = index.subclasses[descriptor].orEmpty().sorted()
        if (subs.isNotEmpty()) {
            lines += "Direct subclasses defined here (${subs.size}):"
            subs.take(maxResults).forEach { lines += "  ${typeName(it)}  ($it)" }
            if (subs.size > maxResults) truncated = true
        }
        return finishXref(lines, truncated, maxResults)
    }

    // Member: exact signature/type when given, otherwise every overload or field of that name.
    val memberName = memberPart.substringBefore('(').substringBefore(':').trim()
    if (memberName.isEmpty()) throw ApkException("'$target' has no member name after the class.")
    val exactMethod = if (memberPart.contains('(')) "$descriptor->$memberPart" else null
    val exactField = if (memberPart.contains(':')) "$descriptor->$memberPart" else null
    var any = false
    if (kind == "auto" || kind == "method") {
        val keys = if (exactMethod != null) listOf(exactMethod)
            else index.methodRefs.keys.filter { it.startsWith("$descriptor->$memberName(") }.sorted()
        // Also list defined-but-uncalled overloads, so "no callers" is distinguishable from "no such method".
        val definedMethods = defined?.second?.methods?.filter { it.name == memberName }?.map { methodKey(it) }.orEmpty()
        for (key in (keys + definedMethods).distinct().sorted()) {
            any = true
            section("Method $key called by", index.methodRefs[key]?.values)
        }
    }
    if (kind == "auto" || kind == "field") {
        val keys = if (exactField != null) listOf(exactField)
            else index.fieldRefs.keys.filter { it.startsWith("$descriptor->$memberName:") }.sorted()
        val definedFields = defined?.second?.fields?.filter { it.name == memberName }?.map { fieldKey(it) }.orEmpty()
        for (key in (keys + definedFields).distinct().sorted()) {
            any = true
            section("Field $key used by", index.fieldRefs[key]?.values)
        }
    }
    if (!any) {
        lines += "No method or field named '$memberName' is defined in or referenced from $descriptor in $displayPath. " +
            "Check the name with apk_dex_outline_class."
    }
    return finishXref(lines, truncated, maxResults)
}

private fun finishXref(lines: MutableList<String>, truncated: Boolean, maxResults: Int): List<String> {
    if (truncated) lines += "… stopped at $maxResults site(s). Raise max_results (up to ${ApkSession.MAX_SEARCH_RESULTS}) for more."
    return lines
}

/**
 * apk_resource_xref: where one resource is referenced — from binary XML (manifest and compiled
 * res XML), from other resources in the table, and from dex code (integer constants and R-class
 * field values). The resource's own definition is not listed as a reference.
 */
internal fun ApkSession.resourceXref(reference: String, maxResults: Int): List<String> {
    checkOpen()
    val resource = resolveResource(reference)
    val id = resource.resourceId
    val lines = mutableListOf<String>()
    lines += "@${resource.packageName}:${resource.type}/${resource.name} (${ApkSession.hexId(id)}) referenced from:"
    var shown = 0
    var truncated = false
    fun emit(title: String, found: List<String>) {
        lines += "$title (${found.size}):"
        if (found.isEmpty()) {
            lines += "  (none)"
            return
        }
        val room = maxResults - shown
        if (room <= 0) { truncated = true; return }
        found.take(room).forEach { lines += "  $it" }
        shown += minOf(room, found.size)
        if (found.size > room) truncated = true
    }

    emit("Binary XML", xmlReferences(id))
    emit("Other resources", tableReferences(id))
    val index = runCatching { dexIndex() }.getOrNull()
    if (index == null) {
        lines += "Dex code: no readable dex in $displayPath."
    } else {
        val found = mutableListOf<String>()
        index.fieldInitialInts[id]?.sorted()?.forEach { found += "$it  [R-class field value]" }
        index.constInts[id]?.values
            ?.sortedWith(compareByDescending<RefSite> { it.count }.thenBy { it.where })
            ?.forEach { site ->
                found += "${site.where}  [${site.kinds.joinToString(", ")}]" +
                    if (site.count > 1) " x${site.count}" else ""
            }
        emit("Dex code (constant ${ApkSession.hexId(id)})", found)
        lines += "Note: a bare integer constant can coincide with a resource id without being one; " +
            "R-class field values and nearby R references confirm real use."
    }
    if (truncated) lines += "… stopped at $maxResults reference(s). Raise max_results (up to ${ApkSession.MAX_SEARCH_RESULTS}) for more."
    return lines
}

/** Attribute values (and attribute names) in the manifest and compiled res XML that point at [id]. */
private fun ApkSession.xmlReferences(id: Int): List<String> {
    val found = mutableListOf<String>()
    val xmlEntries = entries.filter {
        it.name == ApkSession.MANIFEST || (it.name.startsWith("res/") && it.name.endsWith(".xml"))
    }
    var scanned = 0
    var failed = 0
    for (entry in xmlEntries) {
        if (entry.size == 0L || entry.size > ApkSession.MAX_TEXT_BYTES) continue
        val head = runCatching { entryBytes(entry.name, ApkSession.MAX_TEXT_BYTES) }.getOrNull() ?: continue
        if (!ApkSession.isBinaryXml(head)) continue
        runCatching { tableOrNull() }
        val document = try {
            module().loadResXmlDocument(entry.name)
        } catch (e: Exception) {
            failed++
            continue
        }
        scanned++
        val attributes = document.recursiveAttributes()
        while (attributes.hasNext()) {
            val attribute = attributes.next()
            val isValueRef = attribute.valueType?.isReference == true && attribute.data == id
            val isNameRef = attribute.nameId == id
            if (!isValueRef && !isNameRef) continue
            val element = runCatching { attribute.parentElement?.name }.getOrNull() ?: "?"
            val attrName = runCatching { attribute.name }.getOrNull() ?: "?"
            val line = runCatching { attribute.lineNumber }.getOrNull()?.takeIf { it > 0 }
            found += "${entry.name}: <$element $attrName>" +
                (if (isNameRef && !isValueRef) " (as attribute name)" else "") +
                (line?.let { " line $it" } ?: "")
        }
    }
    if (failed > 0) found += "($failed binary XML file(s) could not be decoded and were skipped; $scanned scanned)"
    return found
}

/** Values inside other resources (aliases, styles, arrays, attr definitions) that point at [id]. */
private fun ApkSession.tableReferences(id: Int): List<String> {
    val table = tableOrNull() ?: return emptyList()
    val found = mutableListOf<String>()
    for (pkg in table.listPackages()) {
        val resources = pkg.resources
        while (resources.hasNext()) {
            val other = resources.next()
            if (other.resourceId == id) continue
            val otherName = "@${other.packageName}:${other.type}/${other.name}"
            val configs = other.iterator()
            while (configs.hasNext()) {
                val entry = configs.next()
                if (!entry.isDefined) continue
                val config = configName(entry)
                val simple = entry.resValue
                if (simple != null && simple.valueType?.isReference == true && simple.data == id) {
                    found += "$otherName [$config] (value)"
                    continue
                }
                val map = runCatching { entry.resTableMapEntry }.getOrNull() ?: continue
                if (runCatching { map.parentId }.getOrNull() == id) {
                    found += "$otherName [$config] (style parent)"
                }
                val items = runCatching { map.listResValueMap() }.getOrNull().orEmpty()
                for (item in items) {
                    val itemName = runCatching { item.decodeName() }.getOrNull()
                    when {
                        item.valueType?.isReference == true && item.data == id ->
                            found += "$otherName [$config] item ${itemName ?: "?"} (value)"
                        runCatching { item.nameId }.getOrNull() == id ->
                            found += "$otherName [$config] item ${itemName ?: "?"} (as attribute name)"
                    }
                }
            }
        }
    }
    return found
}

private const val MAX_CANDIDATES = 100

/** Value types that carry a resource id in their data word. */
private val ValueType.isReference: Boolean
    get() = this == ValueType.REFERENCE || this == ValueType.ATTRIBUTE ||
        this == ValueType.DYNAMIC_REFERENCE || this == ValueType.DYNAMIC_ATTRIBUTE
