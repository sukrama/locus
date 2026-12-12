package dev.locus.core.data.acp

import dev.locus.core.model.CustomAgent

/**
 * One step of installing an agent in Locus's Linux, shown as a row of the install sheet. [subject]: what the row
 * names, where [command] is a script rather than one readable line (an npm package: `name@version`).
 */
data class InstallStep(val kind: Kind, val command: String, val subject: String? = null) {
    enum class Kind {
        /** `apk add …`: Alpine packages the agent needs. */
        PACKAGES,

        /** `npm install -g` of one exact version's tarball from the npm registry, checked against its SHA-512 first. */
        NPM,

        /** A release archive, checked against its published checksum, unpacked and linked. */
        DOWNLOAD,

        /** One of the agent's own settings, changed with its own command for Locus's Linux. */
        SETTING,

        /**
         * Its `command` made to run the agent's JavaScript package with Alpine's Node, where the vendor's own
         * single-file build doesn't run under proot (Copilot).
         */
        NODE_LAUNCHER,
    }
}

/**
 * How Locus signs an agent in on the phone without the terminal (docs/design/external-agents.md,
 * "Signing in"): the vendor's own login [command], run hidden in Locus's Linux ([AgentSignIns]).
 * [tty]: it needs a terminal (an Ink app, a readline prompt), so it runs under util-linux `script`
 * with a wide window (a link isn't wrapped). [env]: flags only (NO_BROWSER), never a secret.
 * [pasteBack]: the vendor's page may end with a code to paste back into the command, so the sheet
 * offers a box for it as soon as the link is shown. [setup]: run first, e.g. choosing the sign-in
 * method in the agent's own settings when its login has no command of its own.
 */
data class AgentLogin(
    val command: String,
    val source: String,
    val tty: Boolean = false,
    val env: Map<String, String> = emptyMap(),
    val pasteBack: Boolean = false,
    val setup: String? = null,
) {
    /** The whole shell line [AgentSignIns] starts. */
    fun shellCommand(): String {
        val run = if (tty) {
            // `script` is in util-linux-misc, not in Alpine's busybox; added once, the first time a terminal is needed.
            "command -v script >/dev/null 2>&1 || apk add --no-progress util-linux-misc >/dev/null 2>&1\n" +
                "exec script -qfec ${dev.locus.core.data.mcp.LocalLaunch.shellQuote("stty cols $TTY_COLUMNS rows $TTY_ROWS 2>/dev/null; exec $command")} /dev/null"
        } else {
            "exec $command"
        }
        return listOfNotNull(setup, run).joinToString("\n")
    }

    companion object {
        /** Wide enough that no sign-in link is wrapped onto two lines. */
        const val TTY_COLUMNS = 1000
        const val TTY_ROWS = 50
    }
}

/**
 * An agent Locus knows how to start. [command] is the ACP launch as one shell line; [binary] is what
 * `command -v` looks for to tell whether it's installed. [phoneInstall] null: it can't run in Locus's
 * Linux (no build for Alpine's musl), only on a desktop over SSH.
 */
data class ExternalAgentSpec(
    val id: String,
    val name: String,
    val command: String,
    val binary: String,
    val phoneInstall: List<InstallStep>?,
    /** What to run in the terminal to sign in, on the phone; null: the agent asks inside the chat. */
    val signIn: String?,
    /** What to run on a desktop to install it, shown when it's missing there. */
    val desktopInstall: String,
    /** What to run on a desktop to sign in. */
    val desktopSignIn: String?,
    /** Signing in on the phone with a sheet instead of the terminal; null: the terminal ([signIn]) or the agent's ACP methods. */
    val login: AgentLogin? = null,
    /**
     * A shell test, run in Locus's Linux, that exits 0 when the agent's sign-in is in place, 1 when it
     * isn't, anything else when it can't tell (e.g. the user chose an API key). Only asks whether the
     * file exists: Locus never reads it. Null: no check.
     */
    val credentialCheck: String? = null,
    /** Signs out on the phone: the vendor's own command, or removing its sign-in file where it has none. */
    val signOut: String? = null,
    /** Bun-built: may stop with "Bad system call" under proot on some phones. */
    val prootRisk: Boolean = false,
    /**
     * The agent must keep its own file and terminal tools: Locus does not advertise the ACP client
     * fs/terminal capabilities to it. OpenCode's free models are refused by its gateway when the
     * request lacks the agent's own read/bash tools, with a misleading "Free usage limit reached"
     * error, while its terminal UI (own tools) works from the same phone and address.
     */
    val ownTools: Boolean = false,
    /**
     * Variables the agent needs in Locus's Linux (not over SSH), set for its launch, its sign-in, its
     * sign-in check and its sign-out ([onPhone]). Flags and paths only, never a secret.
     */
    val phoneEnv: Map<String, String> = emptyMap(),
    /** The source the commands were checked against. */
    val source: String,
    /** A custom agent the user added. */
    val custom: Boolean = false,
) {
    val runsOnPhone: Boolean get() = phoneInstall != null

    /** [command] as Locus's Linux runs it: [phoneEnv] exported first. */
    fun onPhone(command: String): String = if (phoneEnv.isEmpty()) {
        command
    } else {
        phoneEnv.entries.joinToString("; ", postfix = "; ") { (k, v) -> "export $k=${dev.locus.core.data.mcp.LocalLaunch.shellQuote(v)}" } + command
    }

    /** The launch line for [where]: with [phoneEnv] on the phone, as it is over SSH. */
    fun launchCommand(where: ExternalWhere): String = if (where is ExternalWhere.Phone) onPhone(command) else command

    /** The install steps as one script: stops at the first failure, says which step it ran. */
    fun installScript(): String? = phoneInstall?.let { steps ->
        buildString {
            appendLine("set -e")
            if (phoneEnv.isNotEmpty()) appendLine(onPhone("true"))
            steps.forEachIndexed { i, step ->
                appendLine("echo '${STEP_MARK}${i + 1}'")
                appendLine(step.command)
            }
            appendLine("command -v $binary >/dev/null")
            appendLine("echo '$DONE_MARK'")
        }
    }

    companion object {
        /** A line the install script prints before step n (1-based), so the sheet can tick steps off. */
        const val STEP_MARK = "@@locus-step "
        const val DONE_MARK = "@@locus-done"

        fun custom(agent: CustomAgent) = ExternalAgentSpec(
            id = agent.id,
            name = agent.name,
            command = agent.command,
            binary = agent.command.trim().substringBefore(' '),
            phoneInstall = emptyList(),
            signIn = null,
            desktopInstall = "",
            desktopSignIn = null,
            source = "",
            custom = true,
        )
    }
}

/**
 * The agents Locus offers by name (docs/design/external-agents.md, "Agents"). Commands were checked on
 * 2026-12-07 against each vendor's own documentation and the official ACP registry
 * (github.com/agentclientprotocol/registry, commit 1383681, its `agent.json` per agent). Download
 * archives are pinned with the registry's SHA-256; npm packages are pinned to one version and its tarball's
 * SHA-512 ([NpmPackage]).
 */
object AgentCatalog {
    /** Node and npm for the npm-installed agents, and curl for [npmInstall]'s download. */
    private const val NODE = "apk add --no-progress nodejs npm curl"

    /**
     * One npm package at one exact version. [integrity] is the registry's `dist.integrity` for that version
     * (`sha512-<base64>`), copied as published. To move to a newer release: take `version` and `dist.integrity`
     * from `https://registry.npmjs.org/<name>/<version>` (or `/latest`) and replace both.
     */
    class NpmPackage(val name: String, val version: String, val integrity: String) {
        /** The registry's tarball for [version]: `<registry>/<name>/-/<name without scope>-<version>.tgz`. */
        val tarball: String get() = "https://registry.npmjs.org/$name/-/${name.substringAfterLast('/')}-$version.tgz"

        /** [integrity] as the hex digest `sha512sum -c` takes. */
        val sha512: String
            get() {
                require(integrity.startsWith("sha512-")) { "Only sha512 integrity is accepted: $integrity" }
                return java.util.Base64.getDecoder().decode(integrity.removePrefix("sha512-")).joinToString("") { "%02x".format(it) }
            }

        /** `name@version`, as npm writes it. */
        val spec: String get() = "$name@$version"

        /** What a desktop runs, the same version. */
        val desktopInstall: String get() = "npm install -g $spec"
    }

    // registry.npmjs.org/@agentclientprotocol/codex-acp/latest, 2026-12-08.
    internal val CODEX_ACP = NpmPackage(
        "@agentclientprotocol/codex-acp",
        "2.13.0",
        "sha512-qOQd2/H2o7vILcjkSome6njdXgBym5wg8csZCucDuPzgyuy4zkLpuGjrgM+XvpkLEt7zEizXg8bMKOhXhsV4ZQ==",
    )

    // registry.npmjs.org/@github/copilot/latest, 2026-12-08; the version checked under proot (docs/design/external-agents.md).
    internal val COPILOT = NpmPackage(
        "@github/copilot",
        "1.0.122",
        "sha512-FhKXU2IhRNpEm9HWzW8FmD2aosOV0zVRK3Dt03nN0j6Kqod9Weh6Kz73HPf6jOhU+ND0lH4DHHusseSFIupnqg==",
    )

    // registry.npmjs.org/@google/gemini-cli/latest, 2026-12-08.
    internal val GEMINI_CLI = NpmPackage(
        "@google/gemini-cli",
        "0.72.1",
        "sha512-lQMqHXP65wH3XMt1A0DuujKRnEDJ/0QS8kasZZfrr4emwhW68Qglcp8NxFZmUEnLnxzOoYVa9ac7EkNkxb2sGA==",
    )

    /**
     * Installs [pkg] the way [download] installs an archive: fetches its tarball from the registry, checks it
     * against the pinned SHA-512 (a mismatch stops the install), then `npm install -g` that file. The package's
     * own dependencies come from the registry at the versions its package.json allows, each checked by npm
     * against the registry's integrity. `--ignore-scripts`: no install script runs, the package's or a
     * dependency's. None of the three pinned packages has one (their `scripts` on the registry, 2026-12-08), nor
     * do Codex's and Copilot's platform builds; Gemini CLI's optional `node-pty` isn't built, which it runs without.
     */
    internal fun npmInstall(pkg: NpmPackage): String {
        val dir = "\$HOME/.locus-agents/npm"
        val file = "$dir/${pkg.name.substringAfterLast('/')}-${pkg.version}.tgz"
        return listOf(
            "rm -rf \"$dir\" && mkdir -p \"$dir\"",
            "curl -fsSL -o \"$file\" '${pkg.tarball}'",
            "echo \"${pkg.sha512}  $file\" | sha512sum -c -",
            "npm install -g --ignore-scripts --no-audit --no-fund \"$file\"",
            "rm -rf \"$dir\"",
        ).joinToString("\n")
    }

    /**
     * Sets `$@` to the Codex binary codex-acp bundles (`@openai/codex-linux-*`, a musl build: its `vendor/<target>/bin/codex`,
     * next to codex-acp or hoisted beside it), else `codex` on the PATH, else `codex-acp cli` (codex-acp src/CodexCli.ts).
     * Found, not hard-coded: the folder names carry the CPU and npm may hoist the package.
     */
    internal const val CODEX = "p=\$(readlink -f \"\$(command -v codex-acp)\" 2>/dev/null); set -- codex-acp cli; " +
        "command -v codex >/dev/null 2>&1 && set -- codex; " +
        "for f in \"\${p%/dist/*}\"/node_modules/@openai/codex-linux-*/vendor/*/bin/codex \"\${p%/@agentclientprotocol/*}\"/@openai/codex-linux-*/vendor/*/bin/codex; do " +
        "[ -n \"\$p\" ] && [ -x \"\$f\" ] && { set -- \"\$f\"; break; }; done"

    /**
     * Copilot on Alpine's Node instead of its own single-file build. npm's `copilot` starts
     * `@github/copilot-linuxmusl-arm64/copilot`, a Node single executable that under proot can't resolve Node-API
     * symbols ("Node-API symbol napi_… has not been loaded", then SIGABRT; checked on the owner's phone, 1.0.122). That
     * build unpacks its JavaScript package to `~/.cache/copilot/pkg/<platform>/<version>` on its first run, even for
     * `--version` (2 s, offline), and that package runs fine on Alpine's `node`, login and `--acp` included. So: unpack it
     * once, then make `copilot` a script that runs the newest unpacked version with `/usr/bin/node` (it updates itself
     * into a new version folder), or npm's loader when there's none.
     */
    private const val COPILOT_ON_NODE = "copilot --version >/dev/null 2>&1 || true\n" +
        "rm -f /usr/local/bin/copilot\n" +
        "cat > /usr/local/bin/copilot <<'LOCUS_EOF'\n" +
        "#!/bin/sh\n" +
        "d=\$(ls -d \"\$HOME\"/.cache/copilot/pkg/linuxmusl-*/*/ 2>/dev/null | sort -V | tail -n 1)\n" +
        "if [ -n \"\$d\" ] && [ -f \"\${d}index.js\" ]; then exec /usr/bin/node \"\${d}index.js\" \"\$@\"; fi\n" +
        "exec /usr/bin/node /usr/local/lib/node_modules/@github/copilot/npm-loader.js \"\$@\"\n" +
        "LOCUS_EOF\n" +
        "chmod 755 /usr/local/bin/copilot\n" +
        "ls -d \"\$HOME\"/.cache/copilot/pkg/linuxmusl-*/*/index.js >/dev/null"

    /**
     * Sets `security.auth.selectedType` to "oauth-personal" in Gemini CLI's user settings, keeping the rest,
     * so its start-up runs the Google sign-in (with Node, which Gemini CLI itself needs). A settings file
     * that isn't plain JSON is left alone and the sign-in stops with that message (the terminal is the way then).
     */
    private const val GEMINI_PICK_GOOGLE = "d=\"\${GEMINI_CLI_HOME:-\$HOME}/.gemini\"; mkdir -p \"\$d\" && " +
        "node -e 'const fs=require(\"fs\");const f=process.argv[1];let s={};if(fs.existsSync(f)){try{s=JSON.parse(fs.readFileSync(f,\"utf8\"))}catch(e){console.error(\"Locus left \"+f+\" as it is: it is not plain JSON.\");process.exit(3)}}" +
        "s.security=s.security||{};s.security.auth=s.security.auth||{};s.security.auth.selectedType=\"oauth-personal\";" +
        "fs.writeFileSync(f,JSON.stringify(s,null,2))' \"\$d/settings.json\" || exit 3"

    /**
     * Downloads a release archive for this phone's CPU, checks it against its published checksum ([sum]:
     * `sha256sum`, or `sha512sum` where the vendor publishes SHA-512), unpacks it and links [link] -> [path].
     */
    private fun download(id: String, arm64: Pair<String, String>, x64: Pair<String, String>, path: String, link: String, sum: String = "sha256sum"): String {
        val dir = "\$HOME/.locus-agents/$id"
        val unpack = if (arm64.first.endsWith(".zip")) "unzip -q -o \"$dir/pkg\" -d \"$dir\"" else "tar -xzf \"$dir/pkg\" -C \"$dir\""
        return listOf(
            "case \"\$(uname -m)\" in aarch64) U='${arm64.first}'; S='${arm64.second}' ;; x86_64) U='${x64.first}'; S='${x64.second}' ;; *) echo \"No build for \$(uname -m)\"; exit 1 ;; esac",
            "rm -rf \"$dir\" && mkdir -p \"$dir\"",
            "curl -fsSL -o \"$dir/pkg\" \"\$U\"",
            "echo \"\$S  $dir/pkg\" | $sum -c -",
            unpack,
            "rm -f \"$dir/pkg\"",
            "ln -sf \"$dir/$path\" /usr/local/bin/$link",
        ).joinToString("\n")
    }

    val builtIn: List<ExternalAgentSpec> = listOf(
        ExternalAgentSpec(
            id = "claude-acp",
            name = "Claude",
            command = "claude-agent-acp",
            binary = "claude-agent-acp",
            phoneInstall = listOf(
                // "On Alpine, install libgcc and libstdc++ first" (claude-agent-acp README).
                InstallStep(InstallStep.Kind.PACKAGES, "apk add --no-progress bash curl libgcc libstdc++ ripgrep"),
                InstallStep(
                    InstallStep.Kind.DOWNLOAD,
                    download(
                        "claude-acp",
                        "https://github.com/agentclientprotocol/claude-agent-acp/releases/download/v0.115.0/claude-agent-acp-linux-arm64-musl.tar.gz" to
                            "31d28fd9803e76c930b81cd6ee5d952e16041489d45a2c1c583b9deab6a00784",
                        "https://github.com/agentclientprotocol/claude-agent-acp/releases/download/v0.115.0/claude-agent-acp-linux-x64-musl.tar.gz" to
                            "92405cef603e45cf97f204a1db98c7aa31cf0c536fa15d142621fac26a819266",
                        "claude-agent-acp",
                        "claude-agent-acp",
                    ),
                ),
            ),
            // The adapter's own terminal sign-in (src/auth-methods.ts): `--cli auth login --claudeai`.
            signIn = "claude-agent-acp --cli auth login --claudeai",
            // `--cli` runs the bundled Claude Code (claude-agent-acp src/index.ts); `claude auth login` reads a code
            // pasted on stdin when the browser can't reach its localhost callback (code.claude.com/docs/en/authentication).
            login = AgentLogin(
                command = "claude-agent-acp --cli auth login --claudeai",
                source = "https://github.com/agentclientprotocol/claude-agent-acp/blob/af40e384d873fcf0d7fc19371138c6e644b79248/src/auth-methods.ts#L47-L81",
                tty = true,
                pasteBack = true,
            ),
            // "~/.claude/.credentials.json (or under \$CLAUDE_CONFIG_DIR)" (code.claude.com/docs/en/authentication#credential-management).
            credentialCheck = "test -s \"\${CLAUDE_CONFIG_DIR:-\$HOME/.claude}/.credentials.json\"",
            signOut = "claude-agent-acp --cli auth logout",
            desktopInstall = "npm install -g @agentclientprotocol/claude-agent-acp",
            desktopSignIn = "claude auth login",
            prootRisk = true,
            source = "https://github.com/agentclientprotocol/claude-agent-acp",
        ),
        ExternalAgentSpec(
            id = "codex-acp",
            name = "Codex",
            command = "codex-acp",
            binary = "codex-acp",
            phoneInstall = listOf(
                InstallStep(InstallStep.Kind.PACKAGES, NODE),
                InstallStep(InstallStep.Kind.NPM, npmInstall(CODEX_ACP), CODEX_ACP.spec),
            ),
            // The device-code login prints a link and a one-time code (codex-rs/login/src/device_code_auth.rs), for a phone
            // without a localhost browser. Run by the Codex binary codex-acp bundles ([CODEX]): through `codex-acp cli` it
            // printed nothing for 25 s on the phone, while the binary itself printed the link and code at once.
            signIn = "codex-acp cli login --device-auth",
            login = AgentLogin(
                command = "\"\$@\" login --device-auth",
                source = "https://github.com/openai/codex/blob/d280a5008143790a9bd682eea95ae4ada5fd4d1f/codex-rs/login/src/device_code_auth.rs#L149-L163",
                setup = CODEX,
            ),
            // Credentials go to \$CODEX_HOME/auth.json by default (codex-rs/config/src/types.rs AuthCredentialsStoreMode::File).
            credentialCheck = "test -s \"\${CODEX_HOME:-\$HOME/.codex}/auth.json\"",
            signOut = "$CODEX\nexec \"\$@\" logout",
            desktopInstall = CODEX_ACP.desktopInstall,
            desktopSignIn = "codex login",
            source = "https://github.com/agentclientprotocol/codex-acp",
        ),
        ExternalAgentSpec(
            id = "opencode",
            name = "OpenCode",
            command = "opencode acp",
            binary = "opencode",
            phoneInstall = listOf(
                InstallStep(InstallStep.Kind.PACKAGES, "apk add --no-progress bash curl libgcc libstdc++ ripgrep"),
                InstallStep(
                    InstallStep.Kind.DOWNLOAD,
                    download(
                        "opencode",
                        "https://github.com/anomalyco/opencode/releases/download/v2.4.5/opencode-linux-arm64-musl.tar.gz" to
                            "77e69cecf73860933f9b6ef2f5950fb93c54a81ab8fa85908ca01f5167db9af5",
                        "https://github.com/anomalyco/opencode/releases/download/v2.4.5/opencode-linux-x64-musl.tar.gz" to
                            "1e6462599dc1ba45bd94a5c8a30b7a58939a1296ef801512f962cdd1758ed546",
                        "opencode",
                        "opencode",
                    ),
                ),
            ),
            signIn = "opencode auth login",
            // Its login asks which provider first, a picker that needs the terminal (packages/cli/src/ui/prompt.ts): no sheet.
            // No credential check: signing in is optional, as OpenCode's free models work signed out, so a chat
            // opens straight to its model list instead of stopping at a sign-in banner.
            desktopInstall = "curl -fsSL https://opencode.ai/v2/install | bash",
            desktopSignIn = "opencode auth login",
            prootRisk = true,
            ownTools = true,
            source = "https://opencode.ai/docs/acp/",
        ),
        ExternalAgentSpec(
            id = "kiro",
            name = "Kiro CLI",
            command = "kiro-cli acp",
            binary = "kiro-cli",
            phoneInstall = listOf(
                // nodejs: Kiro's ACP engine runs on Node, and the Node it downloads for itself is a glibc build that dies on
                // Alpine ("terminate called after throwing an instance of 'std::system_error'"): Alpine's own is used ([phoneEnv]).
                InstallStep(InstallStep.Kind.PACKAGES, "apk add --no-progress curl unzip nodejs"),
                InstallStep(
                    InstallStep.Kind.DOWNLOAD,
                    download(
                        "kiro",
                        "https://prod.download.cli.kiro.dev/stable/3.8.2/kirocli-aarch64-linux-musl.zip" to
                            "29649dc29eaed38248d974d180682a1b41b96b64fc2b09ba365bdd23a9cdaa67",
                        "https://prod.download.cli.kiro.dev/stable/3.8.2/kirocli-x86_64-linux-musl.zip" to
                            "dcb4204a50cb0b643b3587667401fd00cc1e65b4940da750c1078a216a11f90a",
                        "kirocli/bin/kiro-cli",
                        "kiro-cli",
                    ),
                ),
                // Locus's Linux runs everything as a fake root, so Kiro warns about root on every start, on stderr, which
                // would crowd the agent's own errors out of the chat's banner (`Hide this warning:` line in its binary).
                InstallStep(InstallStep.Kind.SETTING, "kiro-cli settings app.warnOnElevatedPrivileges false || true"),
            ),
            // A device flow: a link and a one-time code (kiro.dev/docs/reference/cli-commands/, `--use-device-flow`).
            signIn = "kiro-cli login --use-device-flow",
            login = AgentLogin(
                command = "kiro-cli login --use-device-flow",
                source = "https://kiro.dev/docs/reference/cli-commands/",
            ),
            // `whoami` exits 1 with "Not logged in" (Amazon Q Developer CLI, which Kiro CLI comes from: crates/chat-cli/src/cli/user.rs).
            credentialCheck = "kiro-cli whoami >/dev/null 2>&1; c=\$?; [ \$c -le 1 ] && exit \$c; exit 2",
            signOut = "kiro-cli logout",
            desktopInstall = "https://kiro.dev/docs/getting-started/installation/",
            desktopSignIn = "kiro-cli login",
            // `KIRO_KAS_NODE_PATH` picks the Node its v3 engine runs on ("Cannot resolve the node binary for the v3 engine:
            // KIRO_KAS_NODE_PATH is not set…", kiro-cli 3.8.2's binary). Replacing its own Node doesn't last: it fetches it again.
            phoneEnv = mapOf("KIRO_KAS_NODE_PATH" to "/usr/bin/node"),
            source = "https://kiro.dev/docs/cli/acp/",
        ),
        ExternalAgentSpec(
            id = "github-copilot-cli",
            name = "GitHub Copilot",
            command = "copilot --acp",
            binary = "copilot",
            phoneInstall = listOf(
                InstallStep(InstallStep.Kind.PACKAGES, NODE),
                // The launcher script below takes npm's place at /usr/local/bin/copilot, where npm won't write over it again.
                InstallStep(InstallStep.Kind.NPM, "rm -f /usr/local/bin/copilot\n" + npmInstall(COPILOT), COPILOT.spec),
                InstallStep(InstallStep.Kind.NODE_LAUNCHER, COPILOT_ON_NODE),
            ),
            // `copilot login` with `--device-code` (docs.github.com …/cli-command-reference): a link and a code. It may
            // ask to keep the token in a plain file when there's no keyring, a question the sheet shows with Yes and No.
            signIn = "copilot login --device-code",
            login = AgentLogin(
                command = "copilot login --device-code",
                source = "https://docs.github.com/en/copilot/how-tos/copilot-cli/set-up-copilot-cli/authenticate-copilot-cli",
                tty = true,
            ),
            // `copilot login` lists the account under "loggedInUsers" in ~/.copilot/config.json (\$COPILOT_HOME), with the token
            // there or in a keyring (seen on the phone after a device-code sign-in). No listed account is signed out.
            credentialCheck = "f=\"\${COPILOT_HOME:-\$HOME/.copilot}/config.json\"; test -s \"\$f\" || exit 1; " +
                "tr -d ' \\t\\r\\n' < \"\$f\" | grep -q '\"loggedInUsers\":\\[{' && exit 0; exit 1",
            desktopInstall = COPILOT.desktopInstall,
            desktopSignIn = "copilot login",
            source = "https://docs.github.com/en/copilot/reference/copilot-cli-reference/acp-server",
        ),
        ExternalAgentSpec(
            id = "antigravity-acp",
            name = "Antigravity",
            command = "agy acp",
            binary = "agy",
            phoneInstall = listOf(
                InstallStep(InstallStep.Kind.PACKAGES, "apk add --no-progress curl tar"),
                // Google's own musl builds, as its installer picks them on Alpine (antigravity.google/cli/install.sh:
                // "linux_${'$'}{arch}_musl" when /lib/libc.musl-*.so.1 is there): manifests/linux_arm64_musl.json and
                // linux_amd64_musl.json, 1.5.26, checked 2026-12-08. A static binary; it updates itself afterwards.
                InstallStep(
                    InstallStep.Kind.DOWNLOAD,
                    download(
                        "agy",
                        "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.26-5842117080252416/linux-arm-musl/cli_linux_arm64_musl.tar.gz" to
                            "8e4fed4ceacc980cdaeafbaa94783073e5a6ce6e7e82dde276c03b35f5c7c7b853b19b88d9ec733c216c0f55968377fbb5becbb10a8f6bbad1d5c48e77e373a1",
                        "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.26-5842117080252416/linux-x64-musl/cli_linux_x64_musl.tar.gz" to
                            "5a4431a730ec72f8bd6e049bc921ca34d310eb6c785f0796c64c08e210cd529c9c6fedee9386653e2dc1820e819341988473114ccc4b597f2159907d00435cb6",
                        "antigravity",
                        "agy",
                        sum = "sha512sum",
                    ),
                ),
            ),
            // ACP's own terminal sign-in: `agy acp --login` ("Log in with Google interactively, then exit (ACP terminal auth)",
            // `agy acp --help`; the `terminal-login` method its initialize lists). It prints a Google link and reads back the
            // code the page shows ("Then paste the authorization code, or the full URL of the page you land on").
            signIn = "agy acp --login",
            login = AgentLogin(
                command = "agy acp --login",
                source = "https://antigravity.google/docs/cli/acp",
                pasteBack = true,
            ),
            // `agy usage` needs a sign-in: without one it says "Please sign in to view account usage" and exits 1. It asks Google
            // (about 7 s on a phone), so a sign-in kept in a file, as on the phone (no keyring), answers first: after
            // `agy acp --login`, ~/.gemini/antigravity-cli/antigravity-oauth-token holds it (seen with agy 1.5.26).
            credentialCheck = "test -s \"\$HOME/.gemini/antigravity-cli/antigravity-oauth-token\" && exit 0; " +
                "out=\$(agy usage </dev/null 2>&1); c=\$?; [ \$c -eq 0 ] && exit 0; " +
                "printf '%s' \"\$out\" | grep -qi 'sign in' && exit 1; exit 2",
            desktopInstall = "curl -fsSL https://antigravity.google/cli/install.sh | bash",
            desktopSignIn = "agy acp --login",
            source = "https://antigravity.google/docs/cli/acp",
        ),
    )

    /**
     * Agents no longer offered but still found by id, so their chats stay readable and can go on: Gemini CLI, replaced
     * by Antigravity (Google's successor to it) on 2026-12-08.
     */
    val legacy: List<ExternalAgentSpec> = listOf(
        ExternalAgentSpec(
            id = "gemini",
            name = "Gemini CLI",
            command = "gemini --acp",
            binary = "gemini",
            phoneInstall = listOf(
                InstallStep(InstallStep.Kind.PACKAGES, NODE),
                InstallStep(InstallStep.Kind.NPM, npmInstall(GEMINI_CLI), GEMINI_CLI.spec),
            ),
            signIn = "gemini",
            // No login command: with NO_BROWSER the Google sign-in prints a link and reads the code the page shows
            // (packages/core/src/code_assist/oauth2.ts, authWithUserCode). It runs at start-up once the settings pick
            // "oauth-personal", before ACP begins (packages/cli/src/gemini.tsx); it stays running, so the sign-in
            // file appearing is what says it worked.
            login = AgentLogin(
                command = "gemini --acp",
                source = "https://github.com/google-gemini/gemini-cli/blob/47337ee168e88a99efc7a3f88fefcb539156d9e6/packages/core/src/code_assist/oauth2.ts#L441-L491",
                tty = true,
                env = mapOf("NO_BROWSER" to "true"),
                pasteBack = true,
                setup = GEMINI_PICK_GOOGLE,
            ),
            // oauth_creds.json under \$GEMINI_CLI_HOME or ~ (oauth2.ts, storage.ts); another method chosen in the settings: can't tell.
            credentialCheck = "d=\"\${GEMINI_CLI_HOME:-\$HOME}/.gemini\"; test -s \"\$d/oauth_creds.json\" && exit 0; " +
                "grep -qE '\"selectedType\"[[:space:]]*:[[:space:]]*\"(gemini-api-key|vertex-ai|gateway|compute-default-credentials)\"' \"\$d/settings.json\" 2>/dev/null && exit 2; exit 1",
            // What the CLI's own `/auth signout` deletes (packages/cli/src/ui/commands/authCommand.ts); it has no command for it.
            signOut = "rm -f \"\${GEMINI_CLI_HOME:-\$HOME}/.gemini/oauth_creds.json\"",
            desktopInstall = GEMINI_CLI.desktopInstall,
            desktopSignIn = "gemini",
            source = "https://github.com/google-gemini/gemini-cli",
        ),
    )

    fun find(id: String, custom: List<CustomAgent>): ExternalAgentSpec? =
        builtIn.firstOrNull { it.id == id } ?: legacy.firstOrNull { it.id == id } ?: custom.firstOrNull { it.id == id }?.let(ExternalAgentSpec::custom)
}
