package dev.locus.core.model

/**
 * The APK inspection tools (docs/design/apk-tools.md): open an Android app package (APK) from the
 * workspace and read its manifest, entries, resources and dex code. All are discovery-only, so
 * chats made before them keep their tool lists and cached prefixes. Phases 1 and 2 are read-only;
 * the edit and native tools join this object as their phases land.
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

    /** Returns the next page of a paged APK tool result. */
    const val CONTINUE = "apk_continue"

    /** Closes the open APK session. */
    const val CLOSE = "apk_close"

    val ALL: Set<String> = setOf(
        OPEN, LIST_AVAILABLE, LIST, SEARCH, READ_TEXT, READ_BYTES, RESOURCE_READ,
        DEX_OUTLINE_CLASS, DEX_XREF, RESOURCE_XREF, CONTINUE, CLOSE,
    )
}
