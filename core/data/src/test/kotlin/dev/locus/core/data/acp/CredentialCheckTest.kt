package dev.locus.core.data.acp

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Each agent's sign-in check ([ExternalAgentSpec.credentialCheck]) run by a real shell against a made-up
 * home: 0 signed in, 1 not, anything else "can't tell". Stand-in programs play `kiro-cli` and `agy`.
 */
class CredentialCheckTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun spec(id: String) = AgentCatalog.find(id, emptyList())!!

    private fun check(id: String, env: Map<String, String> = emptyMap(), home: File = tmp.root): Int {
        val bin = File(tmp.root, "bin")
        val process = ProcessBuilder("sh", "-c", spec(id).credentialCheck!!)
            .apply {
                environment().clear()
                environment()["HOME"] = home.path
                environment()["PATH"] = "${bin.path}:/usr/bin:/bin"
                environment().putAll(env)
            }
            .redirectErrorStream(true)
            .start()
        process.inputStream.readBytes()
        return process.waitFor()
    }

    private fun file(path: String, text: String = "{}") = File(tmp.root, path).apply { parentFile.mkdirs(); writeText(text) }

    /** A stand-in program on the PATH that prints [out] and exits [code]. */
    private fun program(name: String, out: String, code: Int) {
        File(tmp.root, "bin/$name").apply {
            parentFile.mkdirs()
            writeText("#!/bin/sh\nprintf '%s\\n' '$out'\nexit $code\n")
            setExecutable(true)
        }
    }

    @Test
    fun `Codex is signed in with auth json in its home, or CODEX_HOME`() {
        assertEquals(1, check("codex-acp"))
        file(".codex/auth.json")
        assertEquals(0, check("codex-acp"))
        val other = tmp.newFolder("codex-home")
        assertEquals(1, check("codex-acp", mapOf("CODEX_HOME" to other.path)))
        File(other, "auth.json").writeText("{}")
        assertEquals(0, check("codex-acp", mapOf("CODEX_HOME" to other.path)))
    }

    @Test
    fun `an empty auth json isn't a sign-in`() {
        file(".codex/auth.json", "")
        assertEquals(1, check("codex-acp"))
    }

    @Test
    fun `Claude is signed in with its credentials file, or under CLAUDE_CONFIG_DIR`() {
        assertEquals(1, check("claude-acp"))
        file(".claude/.credentials.json")
        assertEquals(0, check("claude-acp"))
        assertEquals(1, check("claude-acp", mapOf("CLAUDE_CONFIG_DIR" to tmp.newFolder("cc").path)))
    }

    @Test
    fun `Gemini is signed in with Google's credentials, and can't tell when the user chose a key`() {
        assertEquals(1, check("gemini"))
        file(".gemini/settings.json", "{\n  \"security\": { \"auth\": { \"selectedType\": \"gemini-api-key\" } }\n}")
        assertEquals(2, check("gemini"))
        file(".gemini/settings.json", "{\"security\":{\"auth\":{\"selectedType\":\"oauth-personal\"}}}")
        assertEquals(1, check("gemini"))
        file(".gemini/oauth_creds.json")
        assertEquals(0, check("gemini"))
    }

    @Test
    fun `Kiro asks whoami`() {
        program("kiro-cli", "Not logged in", 1)
        assertEquals(1, check("kiro"))
        program("kiro-cli", "Logged in with Builder ID", 0)
        assertEquals(0, check("kiro"))
        program("kiro-cli", "Bad system call", 159)
        assertEquals(2, check("kiro"))
    }

    @Test
    fun `OpenCode sign-in is optional, so it has no credential check`() {
        // Its free models work signed out: a chat must open without a sign-in banner.
        assertNull(spec("opencode").credentialCheck)
    }

    @Test
    fun `Antigravity asks for its usage, which needs a sign-in`() {
        // Verbatim from `agy usage` 1.5.26 on the phone, not signed in (exit 1).
        program("agy", "Error: Please sign in to view account usage. Launch the CLI without arguments to sign in.", 1)
        assertEquals(1, check("antigravity-acp"))
        program("agy", "Daily quota: 12% used", 0)
        assertEquals(0, check("antigravity-acp"))
        // Offline, say: not a word about signing in, so Locus can't tell.
        program("agy", "Error: dial tcp: lookup cloudcode-pa.googleapis.com: no such host", 1)
        assertEquals(2, check("antigravity-acp"))
        // Its sign-in kept in a file (the phone, no keyring) answers without asking Google.
        program("agy", "Error: Please sign in to view account usage.", 1)
        file(".gemini/antigravity-cli/antigravity-oauth-token", "x")
        assertEquals(0, check("antigravity-acp"))
    }

    @Test
    fun `Copilot is signed in when its config lists a logged-in user`() {
        assertEquals(1, check("github-copilot-cli"))
        file(".copilot/config.json", "// managed\n{\n  \"firstLaunchAt\": \"2026-12-08\",\n  \"loggedInUsers\": []\n}")
        assertEquals(1, check("github-copilot-cli"))
        file(".copilot/config.json", "// managed\n{\n  \"loggedInUsers\": [\n    {\n      \"host\": \"https://github.com\",\n      \"login\": \"someone\"\n    }\n  ]\n}")
        assertEquals(0, check("github-copilot-cli"))
        val other = tmp.newFolder("copilot-home")
        assertEquals(1, check("github-copilot-cli", mapOf("COPILOT_HOME" to other.path)))
    }
}
