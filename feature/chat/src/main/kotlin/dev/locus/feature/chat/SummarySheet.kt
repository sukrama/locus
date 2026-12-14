package dev.locus.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.locus.core.designsystem.Accent
import dev.locus.core.designsystem.IconSize
import dev.locus.core.designsystem.Locus
import dev.locus.core.designsystem.LocusIcons
import dev.locus.core.designsystem.LocusSheet
import dev.locus.core.designsystem.LocusType
import dev.locus.core.designsystem.Sizes
import dev.locus.core.designsystem.Spacing
import dev.locus.core.designsystem.Stroke
import dev.locus.core.designsystem.SupportingText
import dev.locus.core.designsystem.WorkingMark
import dev.locus.core.designsystem.accentFor
import dev.locus.core.designsystem.localizedToolLabel
import dev.locus.core.model.ApprovalDecision
import dev.locus.core.model.Envelopes

/** What one row of the Summary timeline is. */
internal enum class SummaryKind { Tool, Thought, Note, Check }

/** How one Summary row ended, or that it is still going. */
internal enum class SummaryStatus { Running, Done, Failed, Refused, NotRun, Plain }

/**
 * One row of the Summary sheet: a step of a turn as a timeline entry. [detail] is what tapping the
 * row opens (the call's input and result, the full thought or note); null when there is nothing
 * more to show than the row itself.
 */
internal data class SummaryStep(
    val key: String,
    val kind: SummaryKind,
    val title: String,
    val status: SummaryStatus,
    val accent: Accent? = null,
    val icon: ImageVector? = null,
    val detail: String? = null,
)

/**
 * A turn's steps as Summary rows, in the order they happened. Wording comes from the caller
 * ([toolLabel], [noteText], [thoughtText]) so this stays testable without resources.
 */
internal fun summarySteps(
    steps: List<ChatItem>,
    activeTool: String?,
    toolLabel: (name: String, argumentsJson: String, done: Boolean) -> String,
    noteText: (ChatItem.Note) -> String,
    thoughtText: (ChatItem.Thought) -> String,
): List<SummaryStep> = steps.mapNotNull { step ->
    when (step) {
        is ChatItem.ToolCall -> {
            val decision = step.result?.decision
            val refused = decision == ApprovalDecision.USER_DENIED ||
                decision == ApprovalDecision.POLICY_DENIED || decision == ApprovalDecision.REVIEWER_DENIED
            val failed = step.result?.isError == true && !refused
            val done = step.result != null && !failed && !refused
            val (accent, icon) = accentFor(step.name)
            SummaryStep(
                key = step.key,
                kind = SummaryKind.Tool,
                title = toolLabel(step.name, step.argumentsJson, done),
                status = when {
                    activeTool == step.name && step.result == null -> SummaryStatus.Running
                    done -> SummaryStatus.Done
                    failed -> SummaryStatus.Failed
                    refused -> SummaryStatus.Refused
                    else -> SummaryStatus.NotRun
                },
                accent = accent,
                icon = icon,
                detail = buildString {
                    append(step.argumentsJson)
                    step.result?.let { append("\n\n").append(Envelopes.strip(it.content).take(DETAIL_CHARS)) }
                },
            )
        }
        is ChatItem.Thought -> SummaryStep(
            key = step.key,
            kind = SummaryKind.Thought,
            title = thoughtText(step),
            status = SummaryStatus.Plain,
            detail = step.text.takeIf { it.isNotBlank() },
        )
        is ChatItem.Note -> SummaryStep(
            key = step.key,
            kind = SummaryKind.Note,
            title = noteText(step),
            status = SummaryStatus.Plain,
            detail = step.ruleOutput?.takeIf { it.isNotBlank() },
        )
        is ChatItem.Verification -> {
            val (accent, icon) = accentFor(step.call.name)
            SummaryStep(
                key = step.key,
                kind = SummaryKind.Check,
                title = toolLabel(step.call.name, step.call.argumentsJson, step.outcome.passed == true),
                status = when (step.outcome.passed) {
                    true -> SummaryStatus.Done
                    false -> SummaryStatus.Failed
                    null -> SummaryStatus.NotRun
                },
                accent = accent,
                icon = icon,
                detail = listOfNotNull(
                    step.outcome.summary,
                    step.outcome.failures.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                    step.call.result?.let { Envelopes.strip(it.content).take(DETAIL_CHARS) },
                ).joinToString("\n\n").takeIf { it.isNotBlank() },
            )
        }
        else -> null
    }
}

private const val DETAIL_CHARS = 8_000

/**
 * The latest step's description, for the row in the chat that opens the sheet: the most recent
 * narration, tool call or check, so the row says what the run is doing (or last did) instead of
 * counting steps. A thought's label is only used when nothing else has happened yet. Null when
 * there is no step to describe.
 */
internal fun latestActivity(
    steps: List<ChatItem>,
    toolLabel: (name: String, argumentsJson: String, done: Boolean) -> String,
    noteText: (ChatItem.Note) -> String,
    thoughtText: (ChatItem.Thought) -> String,
): String? {
    val latest = steps.lastOrNull { it is ChatItem.Note || it is ChatItem.ToolCall || it is ChatItem.Verification }
        ?: steps.lastOrNull { it is ChatItem.Thought }
        ?: return null
    return when (latest) {
        is ChatItem.Note -> noteText(latest)
        is ChatItem.ToolCall -> toolLabel(latest.name, latest.argumentsJson, latest.result != null)
        is ChatItem.Verification -> toolLabel(latest.call.name, latest.call.argumentsJson, latest.outcome.passed != null)
        is ChatItem.Thought -> thoughtText(latest)
        else -> null
    }?.takeIf { it.isNotBlank() }
}

/**
 * The Summary sheet: a turn's steps as a timeline, one row per step with its kind's mark in a
 * circle and a line joining them. Tapping a row with detail opens that step inside the sheet.
 * [steps] is the live list, so a sheet opened mid-run keeps filling in.
 */
@Composable
internal fun SummarySheet(steps: List<ChatItem>, activeTool: String?, onDismiss: () -> Unit) {
    val resources = LocalResources.current
    val rows = remember(steps, activeTool, resources) {
        summarySteps(
            steps = steps,
            activeTool = activeTool,
            toolLabel = { name, args, done -> localizedToolLabel(resources, name, args, done) },
            noteText = { it.shown(resources) },
            thoughtText = { thoughtLabel(resources, it.durationMs) },
        )
    }
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    val open = rows.firstOrNull { it.key == openKey }
    LocusSheet(
        title = open?.title ?: stringResource(R.string.chat_summary_title),
        onDismiss = onDismiss,
        scrollable = false,
        // Opens at half height over the chat; drag up for the full timeline.
        partiallyExpanded = true,
    ) {
        if (open == null) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    SummaryRow(row, first = index == 0, last = index == rows.lastIndex) {
                        if (row.detail != null) openKey = row.key
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Sizes.touchTarget)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.chat_summary_back)) { openKey = null },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(LocusIcons.Back, contentDescription = null, modifier = Modifier.size(IconSize.medium))
                Text(
                    stringResource(R.string.chat_summary_title),
                    modifier = Modifier.padding(start = Spacing.sm),
                    style = LocusType.rowSupporting,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                item(key = open.key) {
                    CodeBlock(stringResource(R.string.chat_summary_detail), open.detail.orEmpty())
                }
            }
        }
    }
}

/** One timeline row: the mark in its circle on the joining line, the step, its state, a chevron. */
@Composable
private fun SummaryRow(step: SummaryStep, first: Boolean, last: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .then(if (step.detail != null) Modifier.clickable(role = Role.Button) { onOpen() } else Modifier)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The joining line runs through the mark's centre, stopping at the first and last row.
        Box(Modifier.width(MarkSize).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxHeight().width(Stroke.hairline)) {
                Box(Modifier.weight(1f).fillMaxWidth().background(if (first) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.outlineVariant))
                Box(Modifier.weight(1f).fillMaxWidth().background(if (last) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.outlineVariant))
            }
            SummaryMark(step)
        }
        Text(
            step.title,
            modifier = Modifier.padding(start = Spacing.md).weight(1f),
            style = LocusType.rowSupporting,
            color = if (step.status == SummaryStatus.Refused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        when (step.status) {
            SummaryStatus.Running -> WorkingMark(Modifier.padding(start = Spacing.sm), compact = true)
            SummaryStatus.Failed -> Icon(
                LocusIcons.Close,
                contentDescription = stringResource(R.string.chat_helper_failed),
                modifier = Modifier.padding(start = Spacing.sm).size(IconSize.small),
                tint = Locus.colors.critical,
            )
            SummaryStatus.Refused -> Text(
                stringResource(R.string.chat_screen_declined),
                modifier = Modifier.padding(start = Spacing.sm),
                style = LocusType.chip,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SummaryStatus.NotRun -> Text(
                stringResource(R.string.chat_screen_not_run),
                modifier = Modifier.padding(start = Spacing.sm),
                style = LocusType.chip,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SummaryStatus.Done, SummaryStatus.Plain -> Unit
        }
        if (step.detail != null) {
            Icon(
                LocusIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(start = Spacing.xs).size(IconSize.small),
            )
        }
    }
}

/** The row's mark: a tool's icon in its accent circle, a thought or note as a plain dot. */
@Composable
private fun SummaryMark(step: SummaryStep) {
    val accent = step.accent
    val icon = step.icon
    if (accent != null && icon != null) {
        Box(
            Modifier.size(MarkSize).clip(CircleShape).background(accent.container())
                .border(Stroke.hairline, accent.color().copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = accent.color(), modifier = Modifier.size(IconSize.small))
        }
    } else {
        Box(
            Modifier.size(MarkSize).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(IconSize.dot).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
        }
    }
}

private val MarkSize = 32.dp
