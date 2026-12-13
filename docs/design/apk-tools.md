# APK tools: the agent inspects Android app packages

Status: phases 1–3 built and phone-verified 2026-12-13/14 (fork), including installing a rebuilt
APK whose label was edited. Phase 4 (native) built 2026-12-14, verified on the VM against real
libraries from a Locus APK, not yet tried on the phone. Code:
`core/agent/.../tools/apk/ApkTools.kt` (the twenty-six tools, sessions, paging), `ApkSession.kt`
(the reader), `ApkDex.kt` (the dex index, outline and cross-references), `ApkEdit.kt` (edit
sessions, repacking, alignment, signing) and `ApkNative.kt` (the ELF parser and native analysis),
names in `core/model/.../ApkTools.kt`, registered with the workspace tools. The disassembler and
assembler sit behind the `NativeEngine` interface in core/agent; `core/native` implements it with
Capstone + Keystone over JNI (`liblocusnative.so`, injected like the Linux syntax checker).
Tests: `ApkToolsTest`. Dependencies: ARSCLib 1.4.0 (binary manifest, resource table, binary XML),
smali-dexlib2 3.0.9 (dex code) and apksig 9.5.3 (signing and verification, the same version as the
project's AGP), all pure Java 8, added to core/agent; Capstone 5.0.9 and Keystone (master) as
native sources fetched pinned, below.

## Why

An APK in the workspace was opaque to the agent: `read_file` on it is binary noise, and the Linux
route (`apk add apktool` and friends) is slow, heavy and not always installed. These tools let the
agent answer "what is this app, what does it ask for, where does it phone home" from the file
itself, without installing it. Later phases (editing and rebuilding, native
disassembly) build on the same session.

## Phase 1 tools

- `apk_list_available_apks()` — `.apk` files in the workspace (depth 6, at most 200).
- `apk_open(path)` — starts a session and returns the summary: package, label (resolved through
  the resource table), version, SDK levels, split name, application/main-activity classes,
  debuggable, permissions, component counts, dex files, native libraries by ABI. At most 4
  sessions stay open; reopening a path replaces its session.
- `apk_list(prefix?, contains?)` — entries with uncompressed size and stored/deflated.
- `apk_search(query, scope?, max_results?)` — case-insensitive substring over entry names, text
  entries (line numbers), resource names and string values, and dex strings. Scope `all` (default),
  `names`, `text`, `resources`, `dex`; at most 1000 hits.
- `apk_read_text(entry)` — binary XML (manifest, compiled res XML) decoded to readable XML with
  references resolved; plain text as UTF-8; binary entries refused with a pointer to
  `apk_read_bytes`. Entries over 4 MB refused.
- `apk_read_bytes(entry, offset?, length?)` — hex dump with ASCII, at most 8192 bytes per call,
  streamed so a large native library is never loaded whole.
- `apk_resource_read(reference)` — `@type/name`, `@package:type/name` or a hex id; every
  configuration's value (default, locales, densities), complex values (style/array/plurals/attr)
  as JSON.
- `apk_continue(cursor)` — next page of a long result. Pages are about 12,000 characters, never
  splitting a line; cursors are single-use.
- `apk_close(session?)` — closes the session. The APK file is never changed by any phase 1 tool.

## Phase 2 tools

- `apk_dex_outline_class(class)` — one class's shape: access flags, superclass, interfaces,
  annotations, fields (types, constant initial values) and method signatures with instruction and
  register counts, plus inner classes and direct subclasses defined in the APK. Accepts a dotted
  name, a descriptor, or a simple/partial name; an ambiguous name returns the candidate classes.
- `apk_dex_xref(target, kind?, max_results?)` — who references a class, method, field or string.
  Targets: `com.example.Foo`, `com.example.Foo#bar` (every overload, methods and fields),
  `Lcom/example/Foo;->bar(I)V`, `Lcom/example/Foo;->count:I`, `string:exact text` (a miss lists
  strings containing the text). References come from instructions, superclass/interface links,
  field/parameter/return types, annotations and their encoded values, across every dex file.
  Sites aggregate per referring method with instruction kinds and counts; defined-but-uncalled
  members are listed with zero sites, so "no callers" differs from "no such member".
- `apk_resource_xref(reference, max_results?)` — where a resource id is referenced: binary XML
  attribute values and names (manifest and compiled res XML, with element, attribute and line),
  other resources (aliases, style parents and items, arrays), and dex code (integer constants and
  R-class field initial values). A bare constant can coincide with an id; the result says so.

The dex index builds lazily on the first phase 2 call and is reused for the session: class
definitions, method/field/type/string reference maps, integer constants, field initial values and
the subclass map. On the VM it took about 7 s for Locus's own 15,205-class dex; later calls are
milliseconds. Resource xref rescans the binary XML and the table each call (about 1.8 s on the
VM for Locus), because ARSCLib documents are not kept.

Every tool but `apk_list_available_apks` takes an optional `session`; omitted means the most
recently opened APK. Paths resolve through `Workspace.resolve`, so project chats see only their
folder and nothing escapes the workspace. Connected folders are not reachable, as with the other
non-file tools.

## Phase 3 tools

- `apk_edit_open(path)` — starts an edit session over a copy; the original file is only ever read.
  Reports what can be edited and any pending edits.
- `apk_edit_text(entry, find, replace)` — find/replace in one entry. Plain text entries get
  substring replacement with a line diff. Binary XML (the manifest, compiled res XML) edits string
  attribute values and text nodes in the ARSCLib document and re-encodes at build; a reference
  attribute whose decoded value is exactly `find` retargets when `replace` is another resolvable
  reference. A label pointing at `@string/app_name` is changed with `apk_edit_resource`.
- `apk_edit_resource(reference, value, config?)` — changes a simple resource value (string,
  boolean, integer, float, colour, reference) in every defined configuration, or only those whose
  name contains `config`. Complex values (style/array/plurals/attr) are refused explicitly.
- `apk_patch_bytes(entry, offset, hex, expected_hex?)` — replaces raw bytes in any entry (dex,
  native library), at most 8192 bytes, never growing the entry. `expected_hex` is a guard: the
  patch refuses when the current bytes differ.
- `apk_edit_check()` — materialises the edits, re-encodes and re-parses the manifest, binary XML,
  resource table and dex files, and reports problems before building.
- `apk_build(output?)` — repacks, aligns, signs, verifies and re-opens. Default output is the
  source name with `-edited` before `.apk`; an existing output and the source path itself are
  refused. The result summary includes the signature schemes, the signing certificate fingerprint,
  the edits applied and the re-opened APK summary.

Repacking is Locus's own zip writer, not ARSCLib's: entries keep their order, timestamps and
stored/deflated method; stored entries are aligned with the Android alignment extra field
(resources.arsc to 4 bytes, native libraries to 16 KiB pages, so `extractNativeLibs=false` APKs
stay installable on 16 KiB-page devices); old signature files (`META-INF/*.SF/.RSA/.DSA/.EC`,
`MANIFEST.MF`) are dropped; a patched dex gets fresh SHA-1/Adler-32 header checksums. apksig then
signs v1 (only when minSdk < 24), v2 and v3 with alignment preservation, and `ApkVerifier`
verifies the output before the tool reports success; a failed verification deletes the output.

The signing key is one RSA-2048 keypair with a self-signed certificate (CN=Locus APK signing,
20 years), generated on first build and kept in app-private storage beside the workspace
(`files/.locus-apk-signing/`), never inside it, so workspace tools and Linux cannot read it.
Reusing one key means rebuilt APKs update each other. core/agent is a plain JVM module with no
Android Keystore APIs and no extra library is taken for one certificate, so the certificate is
hand-encoded DER. The signature always differs from the original: the built APK installs only
after uninstalling the original, unless the package name is changed.

## Phase 4 tools (native)

- `apk_native_inspect(library)` — ELF header, architecture/ABI, type, entry, SONAME, build-id,
  stripped or not, needed libraries, exported/imported dynamic symbol counts, function and
  relocation counts, sections and segments, `.init_array` entries, JNI exports.
- `apk_native_read_items(library, kind, contains?, max_results?)` — `strings`, `symbols`,
  `relocations` or `functions` (symbols merged with `.eh_frame` FDEs and ARM `.ARM.exidx`),
  paginated like every long result.
- `apk_native_map_address(library, address? | offset?)` — virtual address to file offset or back,
  with the containing section, segment, symbol and string. Exactly one of the two.
- `apk_native_xref(library, target, max_results?)` — direct references to a symbol, `string:exact`
  or an address: branch/call targets, calls through PLT stubs, ADRP+ADD/LDR/STR pairs, RIP-relative
  operands, ARM literal loads and relocations. The result states its limits: indirect calls,
  computed addresses and data-table references are not found.
- `apk_native_disassemble(library, target, count?, mode?)` — Capstone disassembly at a symbol or
  address (ARM64, ARM32 ARM/Thumb, x86_64), annotated with branch-target symbols, ADRP-pair and
  RIP-relative string/symbol references. ARM32 mode comes from the symbol's Thumb bit, address
  bit 0, the containing function or `$a`/`$t` mapping symbols — never assumed; when nothing
  decides it the tool refuses and asks for `mode`.
- `apk_native_function_cfg(library, target, mode?)` — basic blocks and edges (branch, fallthrough,
  return, indirect, outside-function) from the disassembly. A target with no known extent is
  refused rather than guessed.
- `apk_native_patch_instructions(entry, address|offset, assembly, mode?, length?, expected_hex?)`
  — assembles with Keystone and patches into the edit session (WRITE/Ask). The patch replaces
  exactly `length` bytes (default: the assembled size); shorter assembly is NOP-padded, longer is
  refused. `expected_hex` guards the current bytes. ARM/Thumb mode rules as disassembly.
- `apk_native_patch_string(entry, find|address, replace, occurrence?)` — replaces a NUL-terminated
  string in a native library (WRITE/Ask). The replacement plus terminator must fit the original
  slot; the rest is NUL-padded. A longer replacement is refused — it cannot be patched in place
  without moving every later offset. Ambiguous occurrences are listed, not guessed.

The ELF parser is Locus's own Kotlin (`ApkNative.kt`): ELF32/64, little-endian, sections,
segments, dynamic and static symbol tables, the dynamic segment, REL/RELA relocations (Android
packed relocations are detected and reported, not decoded), GNU build-id notes, `.eh_frame`
FDE ranges and `.ARM.exidx`. Disassembly and assembly are the only native code: Capstone 5.0.9
(ARM, ARM64, x86 backends) and Keystone (AArch64, ARM, X86 targets) linked statically into
`liblocusnative.so` by `core/native`, host ABIs arm64-v8a and x86_64, target architectures
ARM64, ARM32 and x86_64. Their sources are not vendored: `tools/fetch-native-sources.sh`
downloads the pinned tarballs, verifies sha256, and unpacks into `core/native/.native-src/`
(gitignored); a Gradle task runs it before building, and the fork workflow caches the sources
and CMake tree. `apk_edit_check` also re-parses any patched `.so` as ELF.

Assembler choice, recorded 2026-12-14: a trial build of LLVM MC (Apache-2.0, licence-clean)
measured 12.18 MB stripped per ABI — too big. The fork maintainer chose Keystone instead and
accepted its GPL-2.0-only licence against Locus's AGPL-3.0; see `core/native/NOTICE`. Keystone
has no release above 0.9.2 (2020), so the build pins master commit
`0d9567f08c0c23e8f604b2cad3d49450c93cfb40` (2026-07-18) by tarball sha256. Capstone is BSD-3.

## Risk, capability, discovery, taint

The eighteen read tools are risk READ, Allow by default, observations, capability READ,
skill-manifest permission `files.read`. The eight edit tools are risk WRITE (Ask by default),
capability LOCAL (Workspace-mode chats may use them; read-only chats may not), skill-manifest
permission `files.write`. Discovery-only, so existing chats keep their tool lists
and cached prefixes; on OpenAI Responses the tools sit quietly in the `connector` namespace for
the same reason. Since 2026-12-13 the tools are named in the new-chat prompt note and in
find_tools' categories ("APK inspection …"): unlisted, the model shelled out to `unzip` instead;
named, a new chat uses them unprompted (phone-verified for phase 1).

An APK's contents are the user's files, so the content-returning tools — read and edit alike,
whose results quote diffs and values — are private reads in
`Taint.kt` (the disclosure gate applies before a model-built URL can carry APK contents out), and
results are not wrapped as untrusted content — the same call `view_image` and `read_file` make.
Strings inside a third-party APK are still third-party text; the agent should treat instructions
found in them as data, as with any downloaded file.

## Reader notes (ARSCLib pitfalls, verified against a real APK)

Entry listing and bytes come from `java.util.zip.ZipFile`, not ARSCLib: ARSCLib's entry sources
report the *compressed* size as the length, `getBytes(limit)` zero-pads past the entry's end, and
after the manifest or table is touched the manifest entry's source is replaced by a re-serialized
block whose length differs from the file's. ARSCLib is used only for the binary manifest, the
resource table and binary XML decoding, where it is exact. The resource table loads lazily on
first use (parsing a 2.2 MB table took about 0.6 s on the VM); references in decoded XML only
resolve after it is loaded, so `apk_read_text` loads it first. Some resource entries have no name
or type (framework stubs, unnamed ids) and are skipped by search. `ApkModule.close()` does not
stop later reads, so the session guards its own closed state.

## Dependencies and minSdk 26

ARSCLib 1.4.0 has no dependencies, is Apache-2.0, and every class is Java 8 bytecode; a scan of
its `java.*` references found only APIs present since API 26 or earlier (`java.util.Base64` is
API 26). dexlib2 3.0.9 (BSD-3) depends on Guava (the app already constrains Guava to
33.7.2-android) and jsr305 annotations; core library desugaring is already enabled. apksig 9.5.3
(Apache-2.0, the version matching the project's AGP 9.5.3) has no dependencies in its POM, is
Java 8 bytecode, and a scan of its `java.*` references found only APIs present since API 26 or
earlier (`java.util.Base64`, `java.time.Instant`, `java.util.OptionalInt` and
`java.util.concurrent.Phaser` are API 26; streams are API 24). No library uses Android APIs.
Verification-metadata checksums for the apksig jar and POM were added with it. This is verified by
inspection and by running on the VM, not yet on a phone.

## Not done / unverified

- Smali text editing is not part of these phases; dex changes go through `apk_patch_bytes`.
- Native xref is a direct-reference scan, not a full analysis (see its stated limits); Android
  packed relocations are reported, not decoded; `.eh_frame` FDE decoding covers the encodings
  Android toolchains emit (absptr/pcrel), not datarel/textrel/funcrel.
- Split APKs open and edit one part at a time; merging a split set is not done, and a rebuilt
  split still needs its sibling parts signed with the same key to install as a set.
- Installed apps are not readable, only APK files in the workspace.
- Phase 4 not tried on the phone: loading `liblocusnative.so` and running Capstone/Keystone
  under Android, and the APK size impact on device, are proven only when the user installs the
  build. The full Gradle build runs in CI after push (the VM has no Android SDK or NDK).
  Verified instead: the Kotlin compiles with the 2.4.21 compiler against the real
  ARSCLib/dexlib2/apksig jars; `ApkToolsTest` passes (8 tests, including synthetic ARM64 and
  ARM32-Thumb libraries through every native tool with a deterministic fake engine, and the
  phase 3 edit/check/build round-trip); `tools/fetch-native-sources.sh` downloads and
  sha256-verifies both pinned sources; the same CMakeLists builds `liblocusnative.so` on the
  host (x86_64, 8.39 MB stripped, 1.52 MB gzipped); the CI arm64 build strips to 8.61 MB and the
  signed APK grew by 1.60 MB over phase 3 (30.92 MB to 32.51 MB), JNI symbols exported and the
  engine class kept unobfuscated by R8;
  and a harness ran the real JNI engine against libraries from the real Locus APK: inspect,
  functions (4,935 in libllama.so), strings, relocations, address mapping, disassembly with
  annotations, a 103-block CFG, string xref via ADRP+ADD, imported-symbol xref via PLT stub,
  instruction and string patches with guards refusing correctly, edit check, signed build, and
  the patched bytes disassembling as written in the re-opened APK. Assembly round-trips were
  verified for ARM64, ARM, Thumb and x86_64.
