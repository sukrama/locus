package dev.locus.feature.chat

import dev.locus.core.model.ApprovalDecision
import dev.locus.core.model.Part
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SummaryStepsTest {
    private fun rows(steps: List<ChatItem>, activeTool: String? = null) = summarySteps(
        steps = steps,
        activeTool = activeTool,
        toolLabel = { name, _, done -> if (done) "Did $name" else "Do $name" },
        noteText = { it.text },
        thoughtText = { "Thought" },
    )

    @Test
    fun `steps map to timeline rows in order with their states`() {
        val steps = listOf(
            ChatItem.Thought("t1", "reasoning", durationMs = 3_000, inSteps = true),
            ChatItem.Note("n1", "Looking into it"),
            ChatItem.ToolCall("c1", "web_search", """{"query":"x"}""", Part.ToolResult("c1", "web_search", "found")),
            ChatItem.ToolCall("c2", "run_command", """{"command":"false"}""", Part.ToolResult("c2", "run_command", "boom", isError = true)),
            ChatItem.ToolCall("c3", "write_file", "{}", Part.ToolResult("c3", "write_file", "no", isError = true, decision = ApprovalDecision.USER_DENIED)),
            ChatItem.ToolCall("c4", "read_file", "{}", null),
            ChatItem.User("u1", "hi"),
        )
        val rows = rows(steps, activeTool = "read_file")
        assertEquals(
            listOf(SummaryKind.Thought, SummaryKind.Note, SummaryKind.Tool, SummaryKind.Tool, SummaryKind.Tool, SummaryKind.Tool),
            rows.map { it.kind },
        )
        assertEquals(
            listOf(
                SummaryStatus.Plain, SummaryStatus.Plain, SummaryStatus.Done,
                SummaryStatus.Failed, SummaryStatus.Refused, SummaryStatus.Running,
            ),
            rows.map { it.status },
        )
        assertEquals("Did web_search", rows[2].title)
        assertTrue(rows[2].detail!!.contains("found"))
        assertEquals("reasoning", rows[0].detail)
        assertNull(rows[1].detail)
    }

    private fun activity(steps: List<ChatItem>) = latestActivity(
        steps = steps,
        toolLabel = { name, _, done -> if (done) "Did $name" else "Doing $name" },
        noteText = { it.text },
        thoughtText = { "Thought" },
    )

    @Test
    fun `the row describes the latest step, live while it runs`() {
        val steps = listOf(
            ChatItem.Note("n1", "Checking the support."),
            ChatItem.ToolCall("c1", "web_search", "{}", null),
        )
        assertEquals("Doing web_search", activity(steps))
        assertEquals(
            "Checking the support.",
            activity(steps + ChatItem.Note("n2", "Checking the support.") + ChatItem.Thought("t1", "hmm", durationMs = 1_000, inSteps = true)),
        )
        assertEquals("Thought", activity(listOf(ChatItem.Thought("t1", "hmm", durationMs = 1_000, inSteps = true))))
        assertNull(activity(listOf(ChatItem.User("u1", "hi"))))
    }

    @Test
    fun `a call with no result and nothing running is not run`() {
        val rows = rows(listOf(ChatItem.ToolCall("c1", "read_file", "{}", null)))
        assertEquals(SummaryStatus.NotRun, rows.single().status)
    }
}
