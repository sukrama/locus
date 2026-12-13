package dev.locus.core.model

/**
 * The APK inspection tools (docs/design/apk-tools.md): open an Android app package (APK) from the
 * workspace and read its manifest, entries, resources and dex strings. All are discovery-only, so
 * chats made before them keep their tool lists and cached prefixes. Phase 1 is read-only; the edit,
 * dex-outline and native tools join this object as their phases land.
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

    /** Returns the next page of a paged APK tool result. */
    const val CONTINUE = "apk_continue"

    /** Closes the open APK session. */
    const val CLOSE = "apk_close"

    val ALL: Set<String> = setOf(OPEN, LIST_AVAILABLE, LIST, SEARCH, READ_TEXT, READ_BYTES, RESOURCE_READ, CONTINUE, CLOSE)
}
