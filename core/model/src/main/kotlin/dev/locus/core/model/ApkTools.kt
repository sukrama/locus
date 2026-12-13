package dev.locus.core.model

/**
 * The APK tools (docs/design/apk-tools.md): open an Android app package (APK) from the workspace,
 * read its manifest, entries, resources and dex code, and edit it into a new signed APK. All are
 * discovery-only, so chats made before them keep their tool lists and cached prefixes. The read
 * tools never change the file; the edit tools work on a copy and ask before they act. The native
 * tools read the APK's .so libraries (ELF structure, disassembly, cross-references) and patch
 * instructions and strings in the edit copy.
 */
object ApkTools {
    /** Opens an APK file in the workspace and starts a session over it. */
    const val OPEN = "apk_open"

    /** Lists the APK files in the workspace that can be opened. */
    const val LIST_AVAILABLE = "apk_list_available_apks"

    /** Lists entries inside the open APK. */
    const val LIST = "apk_list"

    /** Searches entry names, text entries, resources and dex strings in the open APK. */
    const val SEARCH = "apk_search"

    /** Reads one entry of the open APK as text (binary XML decoded). */
    const val READ_TEXT = "apk_read_text"

    /** Reads a byte range of one entry of the open APK as hex. */
    const val READ_BYTES = "apk_read_bytes"

    /** Reads one resource (by reference or id) from the open APK's resource table. */
    const val RESOURCE_READ = "apk_resource_read"

    /** Outlines one dex class: superclass, interfaces, fields and method signatures. */
    const val DEX_OUTLINE_CLASS = "apk_dex_outline_class"

    /** Cross-references to a dex class, method, field or string: who uses it. */
    const val DEX_XREF = "apk_dex_xref"

    /** Where a resource is referenced: binary XML, other resources, and dex code. */
    const val RESOURCE_XREF = "apk_resource_xref"

    /** Starts an edit session over a copy of an APK; the original is never changed. */
    const val EDIT_OPEN = "apk_edit_open"

    /** Edits a text entry or a binary XML entry (manifest, compiled res XML) in the edit session. */
    const val EDIT_TEXT = "apk_edit_text"

    /** Changes one resource's value in the edit session. */
    const val EDIT_RESOURCE = "apk_edit_resource"

    /** Patches raw bytes of one entry in the edit session, with an expected-bytes guard. */
    const val PATCH_BYTES = "apk_patch_bytes"

    /** Validates the pending edits before building. */
    const val EDIT_CHECK = "apk_edit_check"

    /** Repacks, aligns and signs the edited APK to a new file in the workspace. */
    const val BUILD = "apk_build"

    /** Inspects one native library (.so) in the open APK: ELF header, sections, symbols, needed libraries. */
    const val NATIVE_INSPECT = "apk_native_inspect"

    /** Lists items of one native library: strings, symbols, relocations or functions. */
    const val NATIVE_READ_ITEMS = "apk_native_read_items"

    /** Maps between virtual address, file offset and section/segment in one native library. */
    const val NATIVE_MAP_ADDRESS = "apk_native_map_address"

    /** References to a native symbol, string or address: callers and data references. */
    const val NATIVE_XREF = "apk_native_xref"

    /** Disassembles native code (ARM64, ARM/Thumb, x86_64) at an address or symbol. */
    const val NATIVE_DISASSEMBLE = "apk_native_disassemble"

    /** The basic blocks and edges of one native function. */
    const val NATIVE_FUNCTION_CFG = "apk_native_function_cfg"

    /** Assembles instructions and patches them into a native library in the edit session. */
    const val NATIVE_PATCH_INSTRUCTIONS = "apk_native_patch_instructions"

    /** Patches a string in a native library in the edit session, within its original slot. */
    const val NATIVE_PATCH_STRING = "apk_native_patch_string"

    /** Returns the next page of a paged APK tool result. */
    const val CONTINUE = "apk_continue"

    /** Closes the open APK session. */
    const val CLOSE = "apk_close"

    /** The tools that only look: risk READ, capability READ, skill permission files.read. */
    val READ_TOOLS: Set<String> = setOf(
        OPEN, LIST_AVAILABLE, LIST, SEARCH, READ_TEXT, READ_BYTES, RESOURCE_READ,
        DEX_OUTLINE_CLASS, DEX_XREF, RESOURCE_XREF,
        NATIVE_INSPECT, NATIVE_READ_ITEMS, NATIVE_MAP_ADDRESS, NATIVE_XREF,
        NATIVE_DISASSEMBLE, NATIVE_FUNCTION_CFG, CONTINUE, CLOSE,
    )

    /** The tools that change an APK copy or write a new APK: risk WRITE, capability LOCAL. */
    val EDIT_TOOLS: Set<String> = setOf(
        EDIT_OPEN, EDIT_TEXT, EDIT_RESOURCE, PATCH_BYTES,
        NATIVE_PATCH_INSTRUCTIONS, NATIVE_PATCH_STRING, EDIT_CHECK, BUILD,
    )

    val ALL: Set<String> = READ_TOOLS + EDIT_TOOLS
}
