package dev.locus.feature.chat.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.locus.core.data.acp.AgentInstall
import dev.locus.core.data.acp.AgentQuotaState
import dev.locus.core.data.acp.AgentSignIn
import dev.locus.core.data.acp.ExternalChatState
import dev.locus.core.data.acp.ExternalPhase
import androidx.compose.runtime.CompositionLocalProvider
import dev.locus.core.data.acp.ExternalFileView
import dev.locus.core.data.acp.ExternalWhere
import dev.locus.core.data.repository.TrackedChange
import dev.locus.core.model.ChatScopeSpec
import dev.locus.core.model.MemoryScope
import dev.locus.core.model.Part
import dev.locus.feature.chat.ComposerMentions
import dev.locus.feature.chat.ComposerMentionsViewModel
import dev.locus.feature.chat.ContextMeter
import dev.locus.feature.chat.LocalOpenWorkspaceFile
import dev.locus.feature.chat.rememberComposerMentions
import dev.locus.core.designsystem.BottomDock
import dev.locus.core.designsystem.ConfirmSheet
import dev.locus.core.designsystem.ErrorState
import dev.locus.core.designsystem.IconSize
import dev.locus.core.designsystem.LoadingState
import dev.locus.core.designsystem.LocusIcons
import dev.locus.core.designsystem.LocusScreen
import dev.locus.core.designsystem.LocusType
import dev.locus.core.designsystem.Sizes
import dev.locus.core.designsystem.Spacing
import dev.locus.core.designsystem.SupportingText
import dev.locus.core.designsystem.Tone
import dev.locus.feature.chat.R

/** A chat with an external agent (docs/design/external-agents.md, "The chat"). */
@Composable
fun ExternalChatRoute(
    chatId: String,
    onBack: () -> Unit,
    onOpenTerminal: (String) -> Unit,
    onOpenLinux: () -> Unit,
    /** Opens a workspace file (relative path) in Locus's viewer, at a line when given. */
    onOpenWorkspaceFile: (String, Int?) -> Unit = { _, _ -> },
    /** Opens another external chat (an earlier session of the agent's). */
    onOpenChat: (String) -> Unit = {},
    /** Opens a new chat with another agent, with a draft for its box (`/acp`). */
    onSwitchChat: (id: String, draft: String?) -> Unit = { _, _ -> },
    /** Text for the box on arrival (a new chat started from another with the box's text); the chat's own draft goes first. */
    draft: String? = null,
    viewModel: ExternalChatViewModel = hiltViewModel<ExternalChatViewModel, ExternalChatViewModel.Factory>(key = chatId) { it.create(chatId) },
    mentionsViewModel: ComposerMentionsViewModel = hiltViewModel(key = "external-mentions:$chatId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val header by viewModel.header.collectAsStateWithLifecycle()
    val changed by viewModel.changed.collectAsStateWithLifecycle()
    val install by viewModel.install.collectAsStateWithLifecycle()
    val found by viewModel.found.collectAsStateWithLifecycle()
    val signIn by viewModel.signIn.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val attachments by viewModel.attachments.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val quota by viewModel.quota.collectAsStateWithLifecycle()
    val chatCredits by viewModel.chatCredits.collectAsStateWithLifecycle()
    val others by viewModel.others.collectAsStateWithLifecycle()
    // The `@` list: the session folder's files, for an agent on the phone.
    val where = header?.where
    val projectId = header?.projectId
    val mentionScope = (where as? ExternalWhere.Phone)?.folder?.takeIf { it.isNotEmpty() }?.let { ChatScopeSpec(projectId ?: it, it, MemoryScope.PROJECT_AND_GLOBAL) }
    val mentions = rememberComposerMentions(mentionsViewModel, mentionScope).takeIf { where is ExternalWhere.Phone }
    val pictures = state.agent?.promptImage == true
    CompositionLocalProvider(LocalOpenWorkspaceFile provides { path -> onOpenWorkspaceFile(path, null) }) {
        ExternalChatScreen(
            header = header,
            found = found,
            state = state,
            changed = changed,
            install = install?.takeIf { it.agentId == header?.spec?.id },
            signIn = signIn,
            actions = remember(viewModel) { externalActions(viewModel, onBack, onOpenTerminal, onOpenLinux, onOpenWorkspaceFile, onOpenChat, onSwitchChat) }
                .let { a -> if (pictures) a else a.withoutPictures() },
            initialText = remember(viewModel) { viewModel.savedDraft ?: draft.orEmpty() },
            others = others,
            files = files,
            attachments = attachments,
            mentions = mentions,
            sessions = sessions,
            quota = quota,
            chatCredits = chatCredits,
        )
    }
}

/** What the chat's controls do, wired to [viewModel] and the app's navigation. */
private fun externalActions(
    viewModel: ExternalChatViewModel,
    onBack: () -> Unit,
    onOpenTerminal: (String) -> Unit,
    onOpenLinux: () -> Unit,
    onOpenWorkspaceFile: (String, Int?) -> Unit,
    onOpenChat: (String) -> Unit,
    onSwitchChat: (String, String?) -> Unit,
) = ExternalChatActions(
    onBack = onBack,
    onSend = viewModel::send,
    onStop = { viewModel.stop() },
    onAnswer = { id, option -> viewModel.answer(id, option) },
    onMode = { viewModel.setMode(it) },
    onAuthenticate = { viewModel.authenticate(it) },
    onReconnect = { viewModel.reconnect() },
    onRetry = { viewModel.retry() },
    onDismissFailure = { viewModel.dismissFailure() },
    onTryAnyway = { viewModel.tryAnyway() },
    signIn = SignInActions(
        onStart = viewModel::startSignIn,
        onSubmit = viewModel::submitSignIn,
        onAnswer = viewModel::answerSignIn,
        onCancel = viewModel::cancelSignIn,
        onDismiss = viewModel::dismissSignIn,
        onSignedIn = viewModel::signedIn,
        onTerminal = onOpenTerminal,
    ),
    onInstall = viewModel::install,
    onDismissInstall = { viewModel.dismissInstall() },
    onOpenTerminal = onOpenTerminal,
    onOpenLinux = onOpenLinux,
    onDelete = { viewModel.delete(onBack) },
    changes = viewModel.changeActions,
    onOption = { id, value -> viewModel.setOption(id, value) },
    onAttach = viewModel::attach,
    onRemoveAttachment = viewModel::removeAttachment,
    onStopTerminal = { viewModel.killTerminal(it) },
    onOpenFile = { path, line -> viewModel.workspacePathOf(path)?.let { onOpenWorkspaceFile(it, line) } },
    sessions = SessionsActions(
        onShow = viewModel::showSessions,
        onMore = viewModel::moreSessions,
        onRetry = viewModel::showSessions,
        onHide = viewModel::hideSessions,
        onOpen = { info -> viewModel.openSession(info, onOpenChat) },
    ),
    onRefreshQuota = viewModel::refreshQuota,
    onDraftChange = viewModel::setDraft,
    onUnadopt = viewModel::unadopt,
    onSwitch = { id, draft -> viewModel.switchTo(id, draft, onSwitchChat) },
)

@Composable
internal fun ExternalChatScreen(
    header: ExternalChatHeader?,
    found: Boolean?,
    state: ExternalChatState,
    changed: Map<String, List<TrackedChange>>,
    install: AgentInstall?,
    actions: ExternalChatActions,
    signIn: AgentSignIn? = null,
    /** The composer's text to start with (screenshots). */
    initialText: String = "",
    /** Opens on the agent's output sheet (screenshots). */
    initialOutput: Boolean = false,
    /** False: a chat that needs a sign-in opens with its sheet closed, to show the banner (screenshots). */
    signInSheet: Boolean = true,
    files: Map<String, ExternalFileView> = emptyMap(),
    attachments: List<Part.Attachment> = emptyList(),
    mentions: ComposerMentions? = null,
    /** The earlier sessions sheet; null while closed. */
    sessions: SessionsUi? = null,
    /** The agent's plan quota as known; null: not read. */
    quota: AgentQuotaState? = null,
    /** Credits this chat's turns used (Kiro). */
    chatCredits: Double? = null,
    /** Opens on the usage sheet (screenshots). */
    initialUsage: Boolean = false,
    now: Long = System.currentTimeMillis(),
    /** The other agents, for `/acp` and their words ("Switch to"). */
    others: List<AgentRow> = emptyList(),
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    val setText = { t: String -> text = t; actions.onDraftChange(t) }
    // The sign-in sheet opens by itself when the agent comes to need one; closed, the banner's Sign in opens it again.
    val needsSignIn = state.phase is ExternalPhase.SignIn
    var signInOpen by rememberSaveable { mutableStateOf(needsSignIn && signInSheet) }
    var neededBefore by rememberSaveable { mutableStateOf(needsSignIn) }
    if (needsSignIn != neededBefore) {
        neededBefore = needsSignIn
        signInOpen = needsSignIn
    }
    var outputOpen by rememberSaveable { mutableStateOf(initialOutput) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // The agent's own sheets: "mode", "usage" or "option:<id>".
    var sheet by rememberSaveable { mutableStateOf(if (initialUsage) USAGE_SHEET else null) }
    val plan = header?.let { h -> quotaView(h.spec, (h.where as? ExternalWhere.Ssh)?.hostLabel, quota) }
    LocusScreen(
        title = header?.title ?: header?.spec?.name.orEmpty(),
        onBack = actions.onBack,
        status = header?.let { h -> { HeaderLine(h) } },
        actions = {
            if (header != null) {
                UsageButton(state, plan != null) { sheet = USAGE_SHEET }
                ChatMenu(state.connecting, actions.onReconnect, onSessions = actions.sessions.onShow.takeIf { state.agent?.listSessions == true }) { confirmDelete = true }
            }
        },
        bottomBar = {
            if (header != null) {
                val sheets = DockSheets(onSignIn = { signInOpen = true }, onOutput = { outputOpen = true })
                val offer = ComposerOffer(
                    attachments = attachments,
                    onAttach = actions.onAttach,
                    onRemoveAttachment = actions.onRemoveAttachment,
                    mentions = mentions,
                    onOption = { o -> sheet = if (o == null) MODE_SHEET else OPTION_SHEET + o.id },
                    onToggle = { o, on -> actions.onOption(o.id, on.toString()) },
                    switchTo = rememberAgentSwitch(header, state, others, setText, actions.onSwitch),
                )
                ChatDock(header, state, actions, sheets, text, onTextChange = setText, offer) {
                    actions.onSend(text)
                    text = ""
                }
            }
        },
    ) { padding ->
        val extras = TranscriptExtras(files, ExternalToolActions(actions.onStopTerminal, actions.onOpenFile))
        ChatBody(header, found, state, changed, actions, padding, extras)
    }
    if (header != null) AgentSheets(header, state, actions, sessions, sheet, UsagePlan(plan, now, chatCredits)) { sheet = null }
    if (confirmDelete) DeleteSheet(header?.spec?.name.orEmpty(), onDelete = { confirmDelete = false; actions.onDelete() }) { confirmDelete = false }
    if (header != null) {
        ChatSheets(
            header, state, install, signIn, actions,
            signInOpen = signInOpen && needsSignIn,
            outputOpen = outputOpen,
            onCloseSignIn = { signInOpen = false },
            onCloseOutput = { outputOpen = false },
        )
    }
}

/** Deleting the chat: asked first. */
@Composable
private fun DeleteSheet(agentName: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    ConfirmSheet(
        title = stringResource(R.string.external_delete_title),
        message = stringResource(R.string.external_delete_body, agentName),
        confirmLabel = stringResource(R.string.external_delete),
        onConfirm = onDelete,
        onDismiss = onDismiss,
        tone = Tone.Critical,
    )
}

/** The agent's option, mode, usage and earlier-sessions sheets; [sheet] names the open one of the first three. */
@Composable
private fun AgentSheets(header: ExternalChatHeader, state: ExternalChatState, actions: ExternalChatActions, sessions: SessionsUi?, sheet: String?, plan: UsagePlan, close: () -> Unit) {
    val option = sheet?.removePrefix(OPTION_SHEET)?.takeIf { sheet.startsWith(OPTION_SHEET) }?.let { id -> state.options.firstOrNull { it.id == id } }
    val usage = state.transcript.usage
    val modes = state.modePicker
    when {
        option != null -> OptionSheet(option, onPick = { close(); actions.onOption(option.id, it) }, onDismiss = close)
        sheet == USAGE_SHEET && (usage != null || plan.view != null) -> UsageSheet(
            header.spec.name, usage, onDismiss = close,
            plan = plan,
            onRefreshQuota = actions.onRefreshQuota,
            onTerminal = { command -> close(); actions.onOpenTerminal(command) },
        )
        sheet == MODE_SHEET && modes != null -> ExternalModeSheet(modes, onPick = { close(); actions.onMode(it) }, onDismiss = close)
    }
    if (sessions != null) {
        SessionsSheet(header.spec.name, sessions, onOpen = actions.sessions.onOpen, onMore = actions.sessions.onMore, onRetry = actions.sessions.onRetry, onDismiss = actions.sessions.onHide)
    }
}

private const val MODE_SHEET = "mode"
private const val USAGE_SHEET = "usage"
private const val OPTION_SHEET = "option:"

@Composable
private fun ChatBody(
    header: ExternalChatHeader?,
    found: Boolean?,
    state: ExternalChatState,
    changed: Map<String, List<TrackedChange>>,
    actions: ExternalChatActions,
    padding: PaddingValues,
    extras: TranscriptExtras = TranscriptExtras(),
) {
    when {
        found == false -> ErrorState(
            stringResource(R.string.external_gone_title),
            stringResource(R.string.external_gone_body),
            onRetry = null,
            modifier = Modifier.padding(padding),
            action = { OutlinedButton(onClick = actions.onBack) { Text(stringResource(R.string.external_back)) } },
        )
        header == null -> LoadingState(Modifier.padding(padding))
        state.transcript.items.isEmpty() -> EmptyChat(header, Modifier.padding(padding), onUnadopt = actions.onUnadopt.takeIf { header.adopted && state.queued == null && !state.working })
        else -> Transcript(state, changed, actions.changes, header.spec.name, padding, extras)
    }
}

/** The top bar's menu: the agent's earlier sessions (when it lists them), Reconnect and Delete. */
@Composable
private fun ChatMenu(connecting: Boolean, onReconnect: () -> Unit, onSessions: (() -> Unit)?, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(LocusIcons.More, contentDescription = stringResource(R.string.external_more)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            onSessions?.let { show ->
                DropdownMenuItem(text = { Text(stringResource(R.string.external_sessions_title)) }, onClick = { menu = false; show() })
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.external_reconnect)) },
                enabled = !connecting,
                onClick = { menu = false; onReconnect() },
            )
            DropdownMenuItem(text = { Text(stringResource(R.string.external_delete)) }, onClick = { menu = false; onDelete() })
        }
    }
}

/** The bottom: what stands in the way (starting, signing in, a problem), the agent's questions, then the composer. */
@Composable
private fun ChatDock(
    header: ExternalChatHeader,
    state: ExternalChatState,
    actions: ExternalChatActions,
    sheets: DockSheets,
    text: String,
    onTextChange: (String) -> Unit,
    offer: ComposerOffer,
    onSend: () -> Unit,
) {
    BottomDock { Column(Modifier.navigationBarsPadding().imePadding()) {
        // At a large font a long problem or question scrolls in place, so the composer stays on screen.
        Column(Modifier.heightIn(max = Sizes.inlineScroll * 2).verticalScroll(rememberScrollState())) {
            PhaseBanner(header, state, actions, sheets)
            state.permissions.forEach { p -> PermissionCard(p, header.spec.name, actions.onAnswer) }
        }
        ExternalComposer(
            text = text,
            onTextChange = onTextChange,
            state = state,
            header = header,
            onSend = onSend,
            onStop = actions.onStop,
            offer = offer,
        )
    } }
}

/** Under the title: the agent's logo and name, and where it runs. */
@Composable
private fun HeaderLine(header: ExternalChatHeader) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        AgentLogo(header.spec, size = IconSize.medium)
        SupportingText(stringResource(R.string.external_header, header.spec.name, whereLabel(header.where)), maxLines = 1)
    }
}

/** A new chat: who it's with, where, and the one thing to know about its tools. */
@Composable
private fun EmptyChat(header: ExternalChatHeader, modifier: Modifier = Modifier, onUnadopt: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AgentLogo(header.spec, size = IconSize.hero)
        Text(
            stringResource(R.string.external_empty_title, header.spec.name),
            Modifier.padding(top = Spacing.lg),
            style = LocusType.stateTitle,
            textAlign = TextAlign.Center,
        )
        SupportingText(
            stringResource(R.string.external_empty_where, whereLabel(header.where), header.where.cwd),
            Modifier.padding(top = Spacing.sm).widthIn(max = Sizes.readable),
            style = LocusType.rowSupporting,
            textAlign = TextAlign.Center,
        )
        SupportingText(
            stringResource(R.string.external_empty_tools, header.spec.name),
            Modifier.padding(top = Spacing.md).widthIn(max = Sizes.readable),
            textAlign = TextAlign.Center,
        )
        // Turned into the agent's chat from an empty Locus chat: until something is sent, it can go back.
        if (onUnadopt != null) {
            OutlinedButton(onClick = onUnadopt, modifier = Modifier.padding(top = Spacing.lg)) {
                Text(stringResource(R.string.agents_unadopt))
            }
        }
    }
}

/**
 * The other agents for this chat's `/` list (docs/design/unified-agent-chats.md, "Slash commands"): `/acp` and their
 * words, after the agent's own commands, which win when a word is both. A pick starts a new chat with that agent
 * where this one runs, the text after the word in its box.
 */
@Composable
private fun rememberAgentSwitch(
    header: ExternalChatHeader,
    state: ExternalChatState,
    others: List<AgentRow>,
    onTextChange: (String) -> Unit,
    onSwitch: (String, String) -> Unit,
): dev.locus.feature.chat.ComposerAgentSlash? {
    if (others.isEmpty()) return null
    val own = remember(state.commands) { state.commands.map { it.word.lowercase() }.toSet() }
    val specs = others.map { it.spec }
    val shortcuts = remember(specs, own) {
        dev.locus.feature.chat.AgentShortcuts.of(specs, own).mapNotNull { s ->
            val free = s.words.filter { it !in own }
            free.firstOrNull()?.let { s.copy(word = it, aliases = free.drop(1)) }
        }
    }
    // On a computer, the new chat runs there too; on the phone, only agents that run on the phone can.
    val machine = (header.where as? ExternalWhere.Ssh)?.let { AgentMachine(it.hostId, it.hostLabel, it.cwd) }
    val switch by androidx.compose.runtime.rememberUpdatedState(onSwitch)
    return remember(shortcuts, others, machine) {
        dev.locus.feature.chat.ComposerAgentSlash(
            shortcuts,
            dev.locus.feature.chat.AgentPickerData(agents = others, machine = machine),
            temporary = false,
            onPick = { id, draft -> onTextChange(draft); switch(id, draft) },
            onAcp = { onTextChange("/acp ") },
        )
    }
}
