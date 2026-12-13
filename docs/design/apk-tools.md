# APK tools: the agent inspects Android app packages

Status: phase 1 built and phone-verified 2026-12-13 (fork); phase 2 (dex outline/xref, resource
xref) built the same day, not yet tried on the phone. Code:
`core/agent/.../tools/apk/ApkTools.kt` (the twelve tools, sessions, paging), `ApkSession.kt` (the
reader) and `ApkDex.kt` (the dex index, outline and cross-references), names in
`core/model/.../ApkTools.kt`, registered with the workspace tools. Tests: `ApkToolsTest`.
Dependencies: ARSCLib 1.4.0 (binary manifest, resource table, binary XML) and smali-dexlib2 3.0.9
(dex code), both pure Java 8, added to core/agent.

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

## Risk, capability, discovery, taint

Risk READ, Allow by default, observations (read-only and plan modes allow them), capability READ,
skill-manifest permission `files.read`. Discovery-only, so existing chats keep their tool lists
and cached prefixes; on OpenAI Responses the tools sit quietly in the `connector` namespace for
the same reason. Since 2026-12-13 the tools are named in the new-chat prompt note and in
find_tools' categories ("APK inspection …"): unlisted, the model shelled out to `unzip` instead;
named, a new chat uses them unprompted (phone-verified for phase 1).

An APK's contents are the user's files, so the content-returning tools are private reads in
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
33.7.2-android) and jsr305 annotations; core library desugaring is already enabled. Neither
library uses Android APIs. This is verified by inspection and by running on the VM, not yet on a
phone.

## Not done / unverified

- The edit and native tools are later phases.
- Split APKs open one part at a time; merging a split set is not done.
- Installed apps are not readable, only APK files in the workspace.
- Phase 2 not tried on the phone; the full Gradle build runs in CI after push (the VM has no
  Android SDK). Verified instead: the code compiles with the Kotlin 2.4.21 compiler against the
  real ARSCLib/dexlib2 jars, `ApkToolsTest` passes (5 tests, including a real dex built with
  dexlib2's writer for outline/xref), and a harness ran the phase 2 tools against a real 30 MB
  Locus APK (15,205 classes): outline by simple and dotted name, ambiguous-name candidates,
  class/method/string/framework-method xref, and resource xref by name and id finding the
  manifest label/icon references, a style-item reference and dex constants.
