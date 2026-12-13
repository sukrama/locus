package dev.locus.core.agent.home

/**
 * Skills that ship with Locus. [AgentHome.seedBuiltInSkills] writes each one into `skills/` once,
 * through the same seal as an approved skill, so it shows in Library → Skills as active and the
 * model finds it in the skill catalog. Seeding is recorded in a marker file: deleting a built-in
 * skill is the user's choice and it is not resurrected on the next start.
 */
object BuiltInSkills {
    data class BuiltIn(val name: String, val description: String, val body: String, val manifest: SkillManifest)

    val ALL: List<BuiltIn> = listOf(
        BuiltIn(
            name = "apk-inspector",
            description = "Inspect, analyse and edit Android APK files in the workspace with the built-in apk_* tools: " +
                "manifest, resources, dex outline/xref, native libraries, disassembly, patching, rebuild and re-sign.",
            manifest = SkillManifest(
                declared = true,
                capabilities = listOf("files.read", "files.write"),
                version = "1.0.0",
            ),
            body = """
                # APK inspector

                Use this skill for any request about an Android package (.apk) in the workspace:
                what is inside it, how it works, where a string/class/resource/native function is
                used, or editing and rebuilding it. Always use the `apk_*` tools (find them with
                find_tools); never shell out to `unzip`, `aapt` or similar for APK work.

                ## Tools, grouped

                - Session/read: `apk_list_available_apks`, `apk_open`, `apk_list`, `apk_search`,
                  `apk_read_text` (binary XML decoded), `apk_read_bytes`, `apk_resource_read`,
                  `apk_continue` (next page of a paged result), `apk_close`.
                - Dex: `apk_dex_outline_class` (fields, methods, superclass, subclasses),
                  `apk_dex_xref` (who references a class, method, field or exact string).
                - Resources: `apk_resource_xref` (where a resource is referenced from XML,
                  other resources, or dex constants).
                - Native: `apk_native_inspect`, `apk_native_read_items`
                  (strings/symbols/relocations/functions), `apk_native_map_address`
                  (virtual address <-> file offset), `apk_native_xref`,
                  `apk_native_disassemble`, `apk_native_function_cfg`.
                - Edit/build: `apk_edit_open`, `apk_edit_text`, `apk_edit_resource`,
                  `apk_patch_bytes`, `apk_native_patch_instructions`,
                  `apk_native_patch_string`, `apk_edit_check`, `apk_build`.

                ## Workflow

                1. `apk_list_available_apks` if the path is not given, then `apk_open` the file.
                   Read the summary first: package, version, SDK levels, permissions,
                   components, dex files, native libraries per ABI.
                2. Explore before concluding: `apk_list` for entries, `apk_search` for strings,
                   `apk_read_text` for the manifest and resource XML, `apk_resource_read`
                   for values in every configuration.
                3. For code questions, outline the class, then xref the exact member or string.
                   Obfuscated names are normal; follow references instead of guessing.
                4. For native code, inspect the `.so`, read its functions/strings, disassemble
                   the function, xref the string/symbol, and use the CFG for control flow.
                   ARM32 has ARM and Thumb modes, decided per function; if a tool asks for
                   the mode, supply it instead of assuming one.
                5. To edit: `apk_edit_open` first (the original is never overwritten), make the
                   smallest edit (`apk_edit_resource` for values, `apk_edit_text` for text and
                   binary XML, `apk_patch_bytes` / `apk_native_patch_instructions` /
                   `apk_native_patch_string` for code), then `apk_edit_check`, then
                   `apk_build`. Verify by re-opening the built APK and checking the change.
                6. Page through large results with `apk_continue` instead of asking for
                   everything at once.

                ## Rules and limits

                - Mutating tools need the user's approval; explain the exact change first.
                - The built APK is signed with the Locus key, not the original signature:
                  installing it requires uninstalling the original first, and apps that check
                  their own signature or use Play Integrity may refuse to run.
                - There is no decompiler: dex answers come from outlines, xref and strings,
                  native answers from disassembly. Say so instead of inventing source code.
                - Split APKs are handled one part at a time; a rebuilt set needs every part
                  re-signed with the same key.
                - A bare integer constant matching a resource id in dex may be a coincidence;
                  confirm resource usage from context before claiming it.
                - Report what the tools actually returned, including zero results; a missing
                  string or caller is a finding, not a failure to hide.
            """.trimIndent(),
        ),
    )
}
