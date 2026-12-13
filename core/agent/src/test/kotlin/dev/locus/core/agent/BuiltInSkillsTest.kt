package dev.locus.core.agent

import dev.locus.core.agent.home.AgentHome
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BuiltInSkillsTest {
    private val dir: File = Files.createTempDirectory("home").toFile()
    private val home = AgentHome(dir)

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun `built-in apk-inspector seeds once as an active skill and stays deleted`() {
        home.seedBuiltInSkills()
        val skill = home.skills().single { it.name == "apk-inspector" }
        assertEquals(false, skill.draft)
        assertTrue(skill.description.contains("apk_*"))
        assertTrue(skill.body.contains("apk_native_patch_instructions"))
        assertTrue(skill.body.contains("apk_build"))
        assertEquals(listOf("files.read", "files.write"), skill.manifest.capabilities)
        assertTrue(home.skillDrafts().isEmpty())

        // Seeding again changes nothing, and deleting it is not undone by the next seed.
        home.seedBuiltInSkills()
        assertEquals(1, home.skills().count { it.name == "apk-inspector" })
        home.removeSkill("apk-inspector")
        home.seedBuiltInSkills()
        assertTrue(home.skills().none { it.name == "apk-inspector" })
    }

    @Test
    fun `seeding never overwrites a skill the user already has`() {
        home.draftSkill("apk-inspector", "Mine.", "My own steps.", emptyMap())
        home.approveSkill("apk-inspector")
        home.seedBuiltInSkills()
        assertEquals("Mine.", home.skill("apk-inspector")?.description)
    }
}
