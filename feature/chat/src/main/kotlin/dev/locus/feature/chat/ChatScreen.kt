package dev.locus.feature.chat

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.locus.core.ui.ApprovalCard
import dev.locus.core.ui.asString
import dev.locus.core.ui.QuestionCard
import dev.locus.core.ui.largeFont
import androidx.compose.runtime.getValue
import dev.locus.core.designsystem.WorkingStatusLine
import dev.locus.core.designsystem.WorkingMark
import dev.locus.core.designsystem.SuggestionRow
import dev.locus.core.designsystem.Motion
import dev.locus.core.designsystem.LocusFeedbackHost
import dev.locus.core.designsystem.LocusFeedbackState
import dev.locus.core.designsystem.ProvideLocusFeedback
import dev.locus.core.designsystem.rememberLocusFeedbackState
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.wrapContentHeight
import dev.locus.core.designsystem.BottomDock
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import android.content.res.Resources
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.semantics
import dev.locus.core.designsystem.AccentTileStack
import dev.locus.core.designsystem.ChatSizes
import dev.locus.core.designsystem.CodeSurface
import dev.locus.core.designsystem.CompactIconButton
import dev.locus.core.designsystem.Emphasis
import dev.locus.core.designsystem.FloatingIconButton
import dev.locus.core.designsystem.IconSize
import dev.locus.core.designsystem.SideOrBelow
import dev.locus.core.designsystem.LocusChip
import dev.locus.core.designsystem.LocusTopBar
import dev.locus.core.designsystem.LocusType
import dev.locus.core.designsystem.Meter
import dev.locus.core.designsystem.MeterSize
import dev.locus.core.designsystem.RowChevron
import dev.locus.core.designsystem.Sizes
import dev.locus.core.designsystem.Stroke
import dev.locus.core.designsystem.SupportingText
import dev.locus.core.designsystem.InlineCode
import dev.locus.core.designsystem.codeSpans
import dev.locus.core.designsystem.UserBubbleShape
import dev.locus.core.designsystem.container
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.locus.core.agent.ApprovalRequest
import dev.locus.core.designsystem.rememberLocalNetworkGate
import dev.locus.core.designsystem.AccentTile
import dev.locus.core.designsystem.Banner
import dev.locus.core.designsystem.CodeTextStyle
import dev.locus.core.designsystem.GroupDivider
import dev.locus.core.designsystem.FloatingLayer
import dev.locus.core.designsystem.Locus
import dev.locus.core.designsystem.LocusCard
import dev.locus.core.designsystem.LocusIcons
import dev.locus.core.designsystem.Spacing
import dev.locus.core.designsystem.StatusLine
import dev.locus.core.designsystem.UiText
import dev.locus.core.designsystem.asString
import dev.locus.core.designsystem.TerminalColors
import dev.locus.core.designsystem.rememberCopyFeedback
import dev.locus.core.designsystem.Tone
import dev.locus.core.designsystem.accentFor
import dev.locus.core.designsystem.color
import dev.locus.core.designsystem.entrance
import dev.locus.core.model.ApprovalDecision
import dev.locus.core.model.Part
import dev.locus.core.designsystem.localizedToolLabel
import dev.locus.core.designsystem.toolActivityText
import dev.locus.core.designsystem.ContextRing
import dev.locus.core.designsystem.LocusSheet
import dev.locus.core.designsystem.CardGroup
import dev.locus.core.designsystem.IconTile
import dev.locus.core.designsystem.ListRow
import dev.locus.core.designsystem.SettingsLink
import dev.locus.core.designsystem.SettingsActionFor
import dev.locus.core.designsystem.hasSettingsAction
import dev.locus.core.model.SettingsDestination
import dev.locus.core.designsystem.compactCount
import dev.locus.core.designsystem.levelColor
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Composable
fun ChatRoute(
    conversationId: String,
    onBack: () -> Unit,
    onOpenBrowser: () -> Unit,
    /** Opens the interactive terminal (the terminal panel's "Open terminal"). */
    onOpenTerminal: () -> Unit = {},
    draft: String? = null,
    /** Opens another chat (a fork of this one), optionally with a draft in its composer. */
    onOpenChat: (id: String, draft: String?) -> Unit = { _, _ -> },
    /** Open at this message (a search result), switching to its branch when it isn't shown. */
    focusMessageId: String? = null,
    /** Opens Activity narrowed to one task's entries (from a task receipt). */
    onOpenActivity: (dev.locus.core.model.TaskActivityFilter) -> Unit = {},
    /** Opens a project's page (from the project chip under the title). */
    onOpenProject: (String) -> Unit = {},
    /** Open voice mode on arrival (the Voice launcher shortcut). */
    startVoice: Boolean = false,
    /** Opens a workspace file in Locus's viewer (a sent file's Open); null sends Open to another app. */
    onOpenWorkspaceFile: ((String) -> Unit)? = null,
    /**
     * Opens Library → Memory at what a "Noted" row saved (docs/design/learning.md): [MemoryLink.PROFILE] for About you,
     * else a note's key (the project's id, empty for general memory, then "/" and the topic).
     */
    onOpenMemory: (String) -> Unit = {},
    /** Coding agents' links from the model sheet (docs/design/unified-agent-chats.md): the Agents screen, Linux, the terminal. */
    agentLinks: AgentPickActions = AgentPickActions(),
) {
    val viewModel = hiltViewModel<ChatViewModel, ChatViewModel.Factory>(key = conversationId) { it.create(conversationId) }
    // Each chat has its own browser; the full-screen browser opened from here shows this chat's.
    LaunchedEffect(viewModel) { viewModel.focusBrowser() }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SaveLoginOffer(viewModel.browser)
    val project by viewModel.projectInfo.collectAsStateWithLifecycle()
    val projectNotice by viewModel.projectNotice.collectAsStateWithLifecycle()
    var projectSheet by remember { mutableStateOf(false) }
    val remote by viewModel.remoteInfo.collectAsStateWithLifecycle()
    var remoteSheet by remember { mutableStateOf(false) }
    val empty = !state.loading && state.items.isEmpty()
    val projectHeader = projectHeader(state, project, remote, onProject = { projectSheet = true }, onRemote = { remoteSheet = true })
    remote?.takeIf { remoteSheet }?.let { info ->
        ChatRemoteSheet(info, onDismiss = { remoteSheet = false }, onOpenProject = { onOpenProject(info.projectId) })
    }
    if (projectSheet) {
        ChatProjectSheet(
            project, empty,
            onDismiss = { projectSheet = false },
            onOpenProject = onOpenProject,
            onMove = viewModel::moveToProject,
            onContinueIn = { id -> viewModel.continueInProject(id) { chat, text -> onOpenChat(chat, text) } },
        )
    }
    val workflows = rememberChatWorkflows(conversationId, project.current, hiltViewModel<ChatWorkflowsViewModel>(key = "workflows-$conversationId"))
    val prompts = rememberComposerPrompts(hiltViewModel<ComposerPromptsViewModel>(key = "prompts-$conversationId"))
    val mentions = rememberChatMentions(conversationId, project.current)
    projectNotice?.let { note ->
        dev.locus.core.designsystem.LocusSheet(title = stringResource(R.string.chat_screen_not_moved), subtitle = note.asString(), onDismiss = viewModel::dismissProjectNotice) {}
    }
    // Read only inside the live bubble (through the lambda), so deltas don't recompose this screen.
    val streaming = viewModel.streamingText.collectAsStateWithLifecycle()
    val streamingText = remember(streaming) { { streaming.value } }
    val reasoning = viewModel.reasoningText.collectAsStateWithLifecycle()
    val reasoningText = remember(reasoning) { { reasoning.value } }
    val sent by viewModel.sent.collectAsStateWithLifecycle()
    val aside by viewModel.aside.collectAsStateWithLifecycle()
    val sendWarning by viewModel.sendWarning.collectAsStateWithLifecycle()
    val heatHold by viewModel.heatHold.collectAsStateWithLifecycle()
    val compareConfirm by viewModel.compareConfirm.collectAsStateWithLifecycle()
    val planRunConfirm by viewModel.planRunConfirm.collectAsStateWithLifecycle()
    val heatServices by viewModel.heatServices.collectAsStateWithLifecycle()
    // Android 17 blocks LAN providers (Ollama, LM Studio…) until the user allows local network access.
    val localNetwork = rememberLocalNetworkGate()
    val send = remember(viewModel, localNetwork) {
        { text: String -> localNetwork.run(viewModel.uiState.value.provider?.baseUrl.orEmpty()) { viewModel.send(text) } }
    }
    val artifactContext = androidx.compose.ui.platform.LocalContext.current
    // The chat screen's message host, made here so what the route sets up reports through it too.
    val feedbackState = rememberLocusFeedbackState()
    // Publish to your own host (docs/design/publish.md): an artifact from its card, the chat from Share chat.
    val publishing: PublishViewModel = hiltViewModel(key = "publish-$conversationId")
    val pageLabels = rememberPageLabels()
    // What an artifact card can do here: save its source into the workspace, share a picture of it, publish it.
    val artifactHost = remember(viewModel, feedbackState, publishing, pageLabels) {
        dev.locus.core.markdown.artifact.ArtifactHost(
            saveToWorkspace = viewModel::saveArtifact,
            shareImage = { name, png -> shareArtifactImage(artifactContext, name, png, feedbackState) },
            publish = { artifact -> publishing.open(PublishSource.Page(conversationId, artifact), pageLabels) },
        )
    }
    // Voice mode (docs/design/voice-mode.md): over the chat, talking to this chat's agent.
    val voiceContext = androidx.compose.ui.platform.LocalContext.current
    val canVoice = remember { android.speech.SpeechRecognizer.isRecognitionAvailable(voiceContext) }
    var voiceOpen by rememberSaveable { mutableStateOf(false) }
    var voiceStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startVoice, canVoice) {
        if (startVoice && !voiceStarted) {
            voiceStarted = true
            voiceOpen = canVoice
        }
    }
    // The steps card's "Memory read" list: Forget a topic in place, and show ones no longer saved.
    val forgottenMemory by viewModel.forgottenMemory.collectAsStateWithLifecycle()
    val memoryReads = remember(viewModel, forgottenMemory) {
        MemoryReadActions(forgotten = forgottenMemory, forget = viewModel::forgetMemoryRead, check = viewModel::checkMemoryReads)
    }
    // The "Noted" row under a reply: Undo in place, Edit in Library (docs/design/learning.md).
    val notedStatus by viewModel.notedStatus.collectAsStateWithLifecycle()
    val noted = remember(viewModel, notedStatus, onOpenMemory) {
        NotedActions(status = notedStatus, undo = viewModel::undoNoted, edit = { viewModel.openNoted(it, onOpenMemory) }, check = viewModel::checkNoted)
    }
    val providerDrafts by viewModel.providerDrafts.collectAsStateWithLifecycle()
    // Coding agents in the model sheet and `/` words (docs/design/unified-agent-chats.md, "Picking an agent").
    val agentPicker by viewModel.agentPicker.collectAsStateWithLifecycle()
    AgentNotice(viewModel, feedbackState)
    val agentActions = remember(viewModel, agentLinks) {
        { draft: () -> String, clear: () -> Unit -> viewModel.agentActions(onOpenChat, draft, clear, agentLinks) }
    }
    val rewindPreview by viewModel.rewindPreview.collectAsStateWithLifecycle()
    // Lock this chat from its top bar, where the phone has a screen lock to ask with (docs/design/app-lock.md).
    val chatLock: ChatLockViewModel = hiltViewModel()
    val lockStatus by chatLock.status.collectAsStateWithLifecycle()
    val locker = rememberChatLocker(chatLock)
    val lockButton: (@Composable () -> Unit)? = lockStatus?.takeIf { it.available || it.isLockedChat(conversationId) }?.let { status ->
        val locked = status.isLockedChat(conversationId)
        ({ ChatLockButton(locked) { locker.toggle(conversationId, !locked, false) } })
    }
    // Other chats waiting for the user: a banner under the title that opens the one waiting longest.
    val waitingChats: WaitingChatsViewModel = hiltViewModel()
    val waitingEntries by waitingChats.entries.collectAsStateWithLifecycle()
    val waiting = remember(waitingEntries, conversationId) { waitingBanner(waitingEntries, exclude = setOf(conversationId)) }
    val publishChat = remember(publishing, pageLabels) {
        {
            val chat = state
            val date = chat.createdAt.takeIf { it > 0 }?.let { java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(java.util.Date(it)) }
            publishing.open(PublishSource.Chat(conversationId, chat.title, date, chat.items), pageLabels)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalChatPublish provides publishChat,
        dev.locus.core.markdown.artifact.LocalArtifactHost provides artifactHost,
        LocalMemoryReads provides memoryReads,
        LocalProviderDrafts provides providerDrafts,
        LocalOpenWorkspaceFile provides onOpenWorkspaceFile,
        LocalBrowserPages provides viewModel::pageAt,
    ) { // (body not re-indented, to keep the diff small)
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    // "Continue in Locus" on an imported archive: a new chat whose first message (a draft the user sends) names this one.
    val continueDraft = state.importedFrom?.let { stringResource(R.string.chat_imported_continue_draft, state.title, it.displayName, conversationId) }
    ChatScreen(
        waiting = waiting,
        onOpenWaiting = { id -> onOpenChat(id, null) },
        lockButton = lockButton,
        onContinueImported = { viewModel.continueImported { id -> onOpenChat(id, continueDraft) } },
        onVoiceMode = if (canVoice) ({ voiceOpen = true }) else null,
        voiceActive = voiceOpen,
        state = state,
        sent = sent,
        onShowSent = viewModel::showSent,
        sentKept = viewModel::sentKept,
        noted = noted,
        onHideSent = viewModel::hideSent,
        streamingText = streamingText,
        onBack = onBack,
        onOpenBrowser = onOpenBrowser,
        onOpenTerminal = onOpenTerminal,
        onSend = send,
        onStop = viewModel::stop,
        onAnswer = viewModel::answer,
        onRemember = viewModel::answerRemembering,
        onDenyWithReason = viewModel::denyWithReason,
        onAnswerQuestion = viewModel::answerQuestion,
        onDismissMessages = viewModel::dismissMessages,
        onResume = viewModel::resume,
        onAttach = viewModel::attach,
        onRemoveAttachment = viewModel::removeAttachment,
        onRemovePick = viewModel::removePick,
        onCompact = viewModel::compactNow,
        onSaveExport = viewModel::saveExport,
        projectHeader = projectHeader,
        feedbackState = feedbackState,
        reasoningText = reasoningText,
        controls = viewModel.controlActions(),
        branches = viewModel.branchActions(onOpenChat),
        queue = QueueActions(
            edit = viewModel::editQueued,
            cancel = viewModel::cancelQueued,
            discard = viewModel::discardQueued,
        ),
        browserView = { modifier -> ChatBrowserView(viewModel.browser, conversationId, modifier) },
        aside = aside,
        asideActions = remember(viewModel) { AsideActions(ask = viewModel::askAside, dismiss = viewModel::dismissAside, clear = viewModel::clearAside) },
        draft = draft,
        savedDraft = remember(viewModel) { viewModel.savedDraft },
        onDraftChange = viewModel::setDraft,
        focusMessageId = focusMessageId,
        onOpenActivity = onOpenActivity,
        sendWarning = sendWarning,
        heatHold = heatHold,
        compareConfirm = compareConfirm,
        planRunConfirm = planRunConfirm,
        heatServices = heatServices,
        heatActions = remember(viewModel) { viewModel.heatActions() },
        warningActions = remember(viewModel) {
            SendWarningActions(switchAndSend = viewModel::switchAndSend, sendAnyway = viewModel::sendAnyway, dismiss = viewModel::dismissSendWarning)
        },
        changes = remember(viewModel) { viewModel.changeActions() },
        workflows = workflows,
        rewindPreview = rewindPreview,
        history = remember(viewModel) { viewModel.historyActions() },
        prompts = prompts,
        mentions = mentions,
        inProject = mentions.inProject,
        agents = agentPicker,
        agentActions = agentActions,
    )
    if (voiceOpen) {
        dev.locus.feature.chat.voice.VoiceMode(
            state = state,
            settings = state.voice,
            onSend = send,
            onAnswer = viewModel::answer,
            blocked = voiceBlocked(sendWarning, heatHold),
            onExit = { voiceOpen = false },
        )
    }
    PublishSheetHost(publishing, chatLock, lockStatus, conversationId)
    }
    }
}

/** The user signed in themselves in the live browser panel: offer to save it (docs/design/browser.md, "Saved logins"). */
@Composable
private fun SaveLoginOffer(browser: dev.locus.core.browser.AgentBrowser) {
    val loginOffer by browser.loginOffer.collectAsStateWithLifecycle()
    val loginScope = androidx.compose.runtime.rememberCoroutineScope()
    loginOffer?.let { offer ->
        dev.locus.core.ui.SaveLoginSheet(
            host = dev.locus.core.model.SiteOrigin.host(offer.origin),
            username = offer.username,
            isUpdate = offer.isUpdate,
            onSave = { user -> loginScope.launch { runCatching { browser.saveOffer(user) } } },
            onNever = { loginScope.launch { runCatching { browser.neverOfferSite() } } },
            onDismiss = browser::dismissOffer,
        )
    }
}

/**
 * The chip under the title: the chat's project, or (when there are projects) a way to put a new chat in one.
 * A temporary chat is never in a project: ChatScreen shows its Temporary line there instead.
 */
private fun projectHeader(
    state: ChatUiState,
    project: ChatProjectInfo,
    remote: ChatRemoteInfo?,
    onProject: () -> Unit,
    onRemote: () -> Unit,
): (@Composable () -> Unit)? {
    val empty = !state.loading && state.items.isEmpty()
    val current = project.current
    return when {
        state.controls.temporary -> null
        current != null -> {
            {
                // A project linked to an SSH machine says so next to its name: "Running on build-server".
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(dev.locus.core.designsystem.Spacing.md)) {
                    ProjectChip(current.name, onClick = onProject)
                    remote?.let { RemoteChip(it, onClick = onRemote) }
                }
            }
        }
        project.all.isNotEmpty() -> { { ProjectChip(stringResource(if (empty) R.string.chat_screen_add_to_project else R.string.chat_screen_no_project), onClick = onProject) } }
        else -> null
    }
}

/** The live browser panel's page: this chat's browser in a WebView, detached on close so it keeps working off screen. */
@Composable
private fun ChatBrowserView(browser: dev.locus.core.browser.AgentBrowser, conversationId: String, modifier: Modifier = Modifier) {
    val activity = androidx.compose.ui.platform.LocalContext.current.findActivity()
    if (activity != null) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { dev.locus.core.browser.WebViewHost(activity, browser, conversationId) },
            modifier = modifier,
            // Detach on close so the browser keeps working off screen.
            onRelease = { host -> host.release() },
        )
    }
}

/** Why voice mode can't send just now: the model can't take the message, or the phone is too hot. */
@Composable
private fun voiceBlocked(sendWarning: SendWarning?, heatHold: HeatHold?): String? = when {
    sendWarning != null -> stringResource(R.string.chat_voice_say_blocked_model)
    heatHold != null -> stringResource(R.string.chat_voice_say_blocked_heat)
    else -> null
}

private fun ChatViewModel.controlActions() = ChatControlActions(
    setModel = ::setModel,
    prepareModels = ::prepareModels,
    toggleFavorite = { toggleFavorite(it) },
    changeModels = { id, change -> changePickerModels(id, change) },
    reloadModels = ::reloadModels,
    setDefaultProvider = { setDefaultProvider(it) },
    setEffort = { setEffort(it) },
    setPlanMode = { setPlanMode(it) },
    setToolEnabled = { key, on -> setToolEnabled(key, on) },
    setBudget = { setBudget(it) },
    answerBudget = { answerBudget(it) },
    setMode = { setMode(it) },
    approvePlan = ::approvePlan,
    cancelPlan = { cancelPlan() },
    runAnyway = ::runAnyway,
    dismissReviewerBlock = ::dismissReviewerBlock,
    setCompare = ::setCompare,
    keepAnswer = ::keepAnswer,
    confirmCompare = ::confirmCompare,
    dismissCompare = ::dismissCompareConfirm,
    setPlanRun = ::setPlanRun,
    confirmPlanRun = ::confirmPlanRun,
    dismissPlanRun = ::dismissPlanRunConfirm,
)

private fun ChatViewModel.branchActions(onOpenChat: (id: String, draft: String?) -> Unit) = BranchActions(
    regenerate = { regenerate(it) },
    edit = ::edit,
    switchTo = { switchBranch(it) },
    fork = { id, user -> fork(id, user, onOpenChat) },
)

private fun ChatViewModel.heatActions() = HeatActions(
    light = ::sendLight, sendAnyway = ::sendDespiteHeat, dismiss = ::dismissHeatHold,
    runDeferred = ::runDeferredNow,
    stopServices = { stopServicesForHeat() }, dismissServices = { dismissHeatServices() },
)

private fun ChatViewModel.changeActions() = ChangeActions(
    check = ::checkUndo,
    checkTurn = ::checkUndoTurn,
    undo = { ids -> undo(ids = ids) },
    undoTurn = { turn -> undo(turnId = turn) },
)

private fun ChatViewModel.historyActions() = HistoryActions(
    prepareRewind = ::prepareRewind,
    confirmRewind = ::confirmRewind,
    dismissRewind = ::dismissRewind,
    summariseFrom = ::summariseFrom,
    useSummary = ::useSummary,
    discardSummary = ::discardSummary,
    editSummary = ::editSummary,
)

/**
 * The publish sheet while one is open. Publishing from a locked chat asks for authentication right
 * before the upload, every time ([PublishPolicy]).
 */
@Composable
private fun PublishSheetHost(publishing: PublishViewModel, chatLock: ChatLockViewModel, lockStatus: dev.locus.core.model.AppLockStatus?, conversationId: String) {
    val ui by publishing.ui.collectAsStateWithLifecycle()
    if (!ui.open) return
    val pages by publishing.pages.collectAsStateWithLifecycle()
    val unlock = dev.locus.core.ui.rememberUnlock(chatLock.appLock, stringResource(R.string.chat_publish_unlock_prompt)) { publishing.publish() }
    val actions = remember(publishing, unlock, lockStatus, conversationId) {
        PublishActions(
            selectHost = publishing::selectHost,
            setIncludeToolResults = publishing::setIncludeToolResults,
            setUpdate = publishing::setUpdate,
            build = publishing::build,
            toConfirm = publishing::toConfirm,
            back = publishing::back,
            publish = { if (PublishPolicy.needsUnlock(lockStatus, conversationId)) unlock.launcher.launch() else publishing.publish() },
            close = publishing::close,
            unpublish = publishing::unpublish,
            forget = publishing::forget,
        )
    }
    PublishSheet(ui, pages, actions)
}

/** The published page's words, in the app's language. */
@Composable
private fun rememberPageLabels(): PageLabels {
    val resources = androidx.compose.ui.platform.LocalResources.current
    return remember(resources) {
        PageLabels(
            you = resources.getString(R.string.chat_publish_page_you),
            locus = resources.getString(R.string.chat_publish_page_locus),
            subtitle = resources.getString(R.string.chat_publish_page_subtitle),
            noDate = resources.getString(R.string.chat_publish_page_no_date),
            summarised = resources.getString(R.string.chat_publish_page_summarised),
            attached = resources.getString(R.string.chat_publish_page_attached),
            sent = resources.getString(R.string.chat_publish_page_sent),
            result = resources.getString(R.string.chat_publish_page_result),
            memoryHidden = resources.getString(R.string.chat_publish_page_memory),
            plan = resources.getString(R.string.chat_publish_page_plan),
            changed = resources.getString(R.string.chat_publish_page_changed),
        )
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ChatScreen(
    state: ChatUiState,
    /** Under the title: the chat's project chip; null when there are no projects. */
    projectHeader: (@Composable () -> Unit)? = null,
    /** Lock or unlock this chat ([ChatLockButton]); null where the phone has no screen lock. */
    lockButton: (@Composable () -> Unit)? = null,
    /** Where the chat's short messages show (above the composer); the route shares it with what it sets up. */
    feedbackState: LocusFeedbackState = rememberLocusFeedbackState(),
    onBack: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenTerminal: () -> Unit = {},
    /** The reply streaming in now; a lambda so only the live bubble reads (and recomposes on) it. */
    streamingText: () -> String = { state.run.streamingText },
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onAnswer: (String, Boolean) -> Unit,
    /** "Allow for this chat" or "Always allow …" on an approval card that offers them. */
    onRemember: (String, dev.locus.core.agent.ApprovalAnswer) -> Unit = { _, _ -> },
    /** Deny with the user's reason for the agent (the card's "Deny with a reason"). */
    onDenyWithReason: ((String, String) -> Unit)? = { _, _ -> },
    onAnswerQuestion: (String, dev.locus.core.agent.tools.QuestionAnswer) -> Unit = { _, _ -> },
    onDismissMessages: () -> Unit,
    onResume: () -> Unit,
    onAttach: (List<android.net.Uri>) -> kotlinx.coroutines.Deferred<Int> = { kotlinx.coroutines.CompletableDeferred(0) },
    onRemoveAttachment: (Part.Attachment) -> Unit = {},
    /** The composer's ✕ on the element picked in the browser for the next message. */
    onRemovePick: () -> Unit = {},
    onCompact: () -> Unit = {},
    browserView: (@Composable (Modifier) -> Unit)? = null,
    draft: String? = null,
    /** The text left unsent in this chat's composer last time (#319); [draft] goes first when there is one. */
    savedDraft: String = "",
    /** The composer's unsent text changed (not a message being edited), to keep it when the chat is left (#319). */
    onDraftChange: (String) -> Unit = {},
    /** The live reasoning; a lambda for the same reason as [streamingText]. */
    reasoningText: () -> String = { state.run.reasoning },
    controls: ChatControlActions = ChatControlActions(),
    branches: BranchActions = BranchActions(),
    queue: QueueActions = QueueActions(),
    /** The "What was sent" sheet; null when closed. */
    sent: SentState? = null,
    /** Opens it for a reply's request (its message id), or the chat's latest request when null. */
    onShowSent: (String?) -> Unit = {},
    /** Whether the request behind a reply (its message id) is still kept in memory, so the sheet can show it. */
    sentKept: (String) -> Boolean = { true },
    onHideSent: () -> Unit = {},
    /** Copies a chat export into the workspace; returns its workspace path. */
    onSaveExport: suspend (name: String, file: java.io.File) -> String = { name, _ -> name },
    focusMessageId: String? = null,
    /** This chat's side questions (`/btw`); null before the first. */
    aside: dev.locus.core.data.agent.SideThread? = null,
    asideActions: AsideActions = AsideActions(),
    changes: ChangeActions = ChangeActions(),
    /** Opens Activity on a task's entries (a receipt's approval counts). */
    onOpenActivity: (dev.locus.core.model.TaskActivityFilter) -> Unit = {},
    /** The chat's model can't take the message just sent ([SendWarning]); null when there's nothing to warn about. */
    sendWarning: SendWarning? = null,
    warningActions: SendWarningActions = SendWarningActions(),
    /** A message held before an on-device reply while the phone is hot or in battery saver ([HeatHold]). */
    heatHold: HeatHold? = null,
    heatActions: HeatActions = HeatActions(),
    /** Linux services running while the phone is critically hot, to suggest stopping (never stopped on its own). */
    heatServices: List<String> = emptyList(),
    /** Saving a task as a workflow and running one (docs/design/workflows.md). */
    workflows: WorkflowActions = WorkflowActions(),
    /** The "Noted" rows under replies that saved to memory (docs/design/learning.md). */
    noted: NotedActions = NotedActions(),
    /** Saved prompts in the composer (docs/design/saved-prompts.md); null where they aren't offered. */
    prompts: ComposerPrompts? = null,
    /** The composer's `@` list of the chat's files; null where it isn't offered. */
    mentions: ComposerMentions? = null,
    /** The chat belongs to a project: the composer offers `/review`, `/test` and `/init`. */
    inProject: Boolean = false,
    /** Opens voice mode over this chat (docs/design/voice-mode.md); null where there's no speech recognizer. */
    onVoiceMode: (() -> Unit)? = null,
    /** Voice mode is open: read-aloud stays quiet. */
    voiceActive: Boolean = false,
    /** What Rewind here would do, while its confirm sheet is open (docs/design/rewind.md). */
    rewindPreview: dev.locus.core.data.agent.RewindPreview? = null,
    history: HistoryActions = HistoryActions(),
    /** Other chats waiting for the user ("2 chats are waiting for you"); null when none is. */
    waiting: WaitingBannerState? = null,
    /** Opens the chat that has waited longest, from that banner. */
    onOpenWaiting: (String) -> Unit = {},
    /** An imported archive's "Continue in Locus" (docs/design/import-chats.md). */
    onContinueImported: () -> Unit = {},
    /** A Compare send waiting for the user's OK on its estimate (docs/design/compare-models.md); null when none. */
    compareConfirm: CompareConfirm? = null,
    /** An approval on another model waiting for the user's OK (docs/design/plan-run.md); null when none. */
    planRunConfirm: PlanRunConfirm? = null,
    /** Coding agents the model sheet offers (docs/design/unified-agent-chats.md); null where they aren't. */
    agents: AgentPickerData? = null,
    /** What picking one does, given the box's text (kept as the draft) and a way to empty the box. */
    agentActions: ((draft: () -> String, clear: () -> Unit) -> AgentPickActions)? = null,
) {
    val ui = ChatScreenState(
        // Opening at a search result: until it's been shown, keep the list where we put it.
        focusState = rememberSaveable { mutableStateOf(focusMessageId) },
        flashKeyState = remember { mutableStateOf<String?>(null) },
        panelState = rememberSaveable { mutableStateOf<LivePanelKind?>(null) },
        // Hoisted so the empty-state suggestions can fill the composer.
        textState = rememberSaveable { mutableStateOf(draft ?: savedDraft) },
        sheetState = rememberSaveable { mutableStateOf<ControlSheet?>(null) },
        // What a temporary chat means, from the Temporary chip under the title.
        temporarySheetState = rememberSaveable { mutableStateOf(false) },
        // The composer's Aside switch: the next Send asks a side question (as `/btw`) instead of messaging the task.
        asideOnState = rememberSaveable { mutableStateOf(false) },
        // Plans the user cancelled here; Cancel also turns plan mode off, which is what persists.
        cancelledPlansState = rememberSaveable { mutableStateOf(listOf<String>()) },
        // The user message being edited: sending makes a branch beside it. Null sends a new message.
        editingState = rememberSaveable { mutableStateOf<String?>(null) },
        // The queued message being edited (steer and queue): sending changes it before it goes.
        editingQueuedState = rememberSaveable { mutableStateOf<String?>(null) },
        // What the composer held when an edit began: it comes back when the edit is sent or cancelled (#319).
        stashedState = rememberSaveable { mutableStateOf<String?>(null) },
        // Summarise from here: the message whose sheet is open.
        summariseFromState = rememberSaveable { mutableStateOf<String?>(null) },
        // A new summary draft opens its editor once; closing it leaves the draft as a card at the end of the chat.
        reviewedDraftState = rememberSaveable { mutableStateOf<String?>(null) },
        reviewingState = rememberSaveable { mutableStateOf(false) },
        // The checkpoint whose summary is being edited.
        editingSummaryState = rememberSaveable { mutableStateOf<String?>(null) },
        showTokensState = remember { mutableStateOf(false) },
        // The error banner's Details: what failed, with the provider's scrubbed answer.
        showFailureState = remember { mutableStateOf(false) },
        // A search result on another branch: switch to it once.
        askedBranchState = rememberSaveable { mutableStateOf(false) },
    )
    HeldSendSheets(ui, sendWarning, warningActions, heatHold, heatActions, compareConfirm, planRunConfirm, controls)
    val composerDraft = ui.composerDraft
    LaunchedEffect(composerDraft) { onDraftChange(composerDraft) }
    // Back leaves an edit (restoring the draft) or the Aside switch before it leaves the chat (#319).
    androidx.activity.compose.BackHandler(enabled = ui.editingAny || ui.asideOn) {
        if (ui.editingAny) ui.endEdit() else ui.asideOn = false
    }
    HistorySheets(state, ui, rewindPreview, history)
    val readAloud = rememberChatReadAloud(state.run.running, voiceActive, state.voice.rate)
    ChatInfoSheets(state, ui, sent, onCompact, showSent = onShowSent, hideSent = onHideSent)
    val listState = rememberLazyListState()
    val live = rememberLiveTranscript(state, listState, streamingText, holdPosition = ui.focus != null)
    val scope = rememberCoroutineScope()
    TranscriptEffects(state, state.rows, listState, ui, branches)
    val receiptActions = rememberReceiptActions(listState, state.rows, scope, ui, workflows, onOpenActivity)
    // The chat hosts its own messages, so they show above the composer rather than over it.
    ProvideLocusFeedback(feedbackState) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { LocusFeedbackHost(feedbackState) },
            topBar = { ChatTopBar(state, ui, ChatHeaderSlots(projectHeader, lockButton, waiting, onOpenWaiting), onBack, onSaveExport) },
            bottomBar = {
                val dock = DockActions(
                    onSend = onSend, onStop = onStop, onResume = onResume, onDismissMessages = onDismissMessages, onCompact = onCompact,
                    onOpenBrowser = onOpenBrowser, onContinueImported = onContinueImported, onAnswer = onAnswer, onRemember = onRemember,
                    onDenyWithReason = onDenyWithReason, onAnswerQuestion = onAnswerQuestion, onAttach = onAttach,
                    onRemoveAttachment = onRemoveAttachment, onRemovePick = onRemovePick, onVoiceMode = onVoiceMode,
                    controls = controls, queue = queue, branches = branches, asideActions = asideActions, heatActions = heatActions,
                    workflows = workflows, aside = aside, heatServices = heatServices, prompts = prompts,
                    composerTools = ChatComposerTools(mentions, inProject, changes, history),
                    agents = agents, agentActions = agentActions,
                )
                ChatDock(state, ui, live.follower, live.index, dock, onJumpToLatest = { scope.launch { live.follower.resume() } })
            },
        ) { padding ->
            // The transcript, beside a live panel when one is open.
            val content = TranscriptContent(listState, state.rows, live.index, live.showLive, { live.shown.value }, reasoningText)
            val actions = TranscriptActions(controls, branches, history, changes, queue, receiptActions, readAloud, workflows, onShowSent, sentKept, noted)
            ChatBody(padding, state, ui, LivePanelHost(browserView, onOpenBrowser, onOpenTerminal), content, actions, onStarters = prompts?.openStarters)
        }
    } // ProvideLocusFeedback
}

/**
 * [ChatScreen]'s own state: the composer's text and the edits that borrow it (#319), which sheet or live
 * panel is open, and the search result being brought into view. [ChatScreen] creates each value, so
 * its saved-state key stays there; this reads and writes them for the screen's parts.
 */
@androidx.compose.runtime.Stable
private data class ChatScreenState(
    private val focusState: MutableState<String?>,
    private val flashKeyState: MutableState<String?>,
    private val panelState: MutableState<LivePanelKind?>,
    private val textState: MutableState<String>,
    private val sheetState: MutableState<ControlSheet?>,
    private val temporarySheetState: MutableState<Boolean>,
    private val asideOnState: MutableState<Boolean>,
    private val cancelledPlansState: MutableState<List<String>>,
    private val editingState: MutableState<String?>,
    private val editingQueuedState: MutableState<String?>,
    private val stashedState: MutableState<String?>,
    private val summariseFromState: MutableState<String?>,
    private val reviewedDraftState: MutableState<String?>,
    private val reviewingState: MutableState<Boolean>,
    private val editingSummaryState: MutableState<String?>,
    private val showTokensState: MutableState<Boolean>,
    private val showFailureState: MutableState<Boolean>,
    private val askedBranchState: MutableState<Boolean>,
) {
    var focus by focusState
    var flashKey by flashKeyState
    var panel by panelState
    var text by textState
    var sheet by sheetState
    var temporarySheet by temporarySheetState
    var asideOn by asideOnState
    var cancelledPlans by cancelledPlansState
    var editing by editingState
    var editingQueued by editingQueuedState
    var stashed by stashedState
    var summariseFrom by summariseFromState
    var reviewedDraft by reviewedDraftState
    var reviewing by reviewingState
    var editingSummary by editingSummaryState
    var showTokens by showTokensState
    var showFailure by showFailureState
    var askedBranch by askedBranchState

    /** A message, or a queued one, is being edited in the composer. */
    val editingAny: Boolean get() = editing != null || editingQueued != null

    /** The draft is what the user typed for a new message; while an edit is open, it's the text set aside. */
    val composerDraft: String get() = if (editingAny) stashed.orEmpty() else text

    fun beginEdit(edited: String) {
        if (editing == null && editingQueued == null) stashed = text
        text = edited
    }

    fun endEdit() {
        when {
            editingQueued != null -> text = stashed.orEmpty()
            // Closing a message's edit over an empty composer keeps its text, to send as a new message
            // (docs/design/branching.md); a draft that was there comes back instead.
            editing != null -> stashed?.takeIf { it.isNotBlank() }?.let { text = it }
        }
        editing = null
        editingQueued = null
        stashed = null
    }

    /** Nothing was sent: the message goes back into the composer, unless the user has typed since. */
    fun restore(message: String) {
        if (text.isBlank()) text = message
    }

    /**
     * The queued message being edited was sent meanwhile: there's nothing left to change, so stop editing
     * (the typed text stays in the box, to send as a new message or clear).
     */
    fun dropQueuedEdit() {
        editingQueued = null
        // The draft set aside for the edit comes back after the typed text, so neither is lost (#319).
        stashed?.takeIf { it.isNotBlank() && it != text }?.let { text = if (text.isBlank()) it else "$text\n\n$it" }
        stashed = null
    }

    /** The composer's Send: a side question, a queued message's or a message's edit, or a new message. */
    fun send(asideActions: AsideActions, queue: QueueActions, branches: BranchActions, canBranch: Boolean, onSend: (String) -> Unit) {
        val target = editing
        val queuedTarget = editingQueued
        // A side question (`/btw …` or the Aside switch) is answered apart: it never edits,
        // queues or sends anything to the task.
        val side = sideCommandFor(text, asideOn)
        if (side != null) {
            asideActions.ask(side)
            asideOn = false
            text = ""
        } else {
            val sent = when {
                queuedTarget != null -> { queue.edit(queuedTarget, text); true }
                // Not started (the chat got busy, which it says): the text and the edit stay (#339).
                target != null && canBranch -> branches.edit(target, text)
                else -> { onSend(text); true }
            }
            if (sent) {
                text = ""
                // An edit sent: the draft set aside for it comes back.
                endEdit()
            }
        }
    }

    fun togglePanel(kind: LivePanelKind) {
        panel = if (panel == kind) null else kind
    }
}

/** What the transcript shows besides its rows: the turn in progress, and the one pass over the rows (#321). */
private class TranscriptContent(
    val list: LazyListState,
    val rows: List<TranscriptRow>,
    val index: TranscriptIndex,
    val showLive: Boolean,
    val streamed: () -> String,
    val reasoning: () -> String,
)

/** What the transcript's rows can do. */
private data class TranscriptActions(
    val controls: ChatControlActions,
    val branches: BranchActions,
    val history: HistoryActions,
    val changes: ChangeActions,
    val queue: QueueActions,
    val receipts: ReceiptActions,
    val readAloud: ReadAloud,
    val workflows: WorkflowActions,
    /** Opens "What was sent" for a reply's request (its message id). */
    val showSent: (String?) -> Unit,
    val sentKept: (String) -> Boolean,
    val noted: NotedActions,
)

/** The header's slots from the route: the project chip, the lock, and other chats waiting. */
private class ChatHeaderSlots(
    val projectHeader: (@Composable () -> Unit)?,
    val lockButton: (@Composable () -> Unit)?,
    val waiting: WaitingBannerState?,
    val onOpenWaiting: (String) -> Unit,
)

/** What a live panel needs from the route: the browser's view, and the full-screen browser and terminal. */
private class LivePanelHost(
    val browserView: (@Composable (Modifier) -> Unit)?,
    val onOpenBrowser: () -> Unit,
    val onOpenTerminal: () -> Unit,
)

/** What the dock under the transcript (its cards and the composer) can do, and what it shows besides the chat's state. */
private data class DockActions(
    val onSend: (String) -> Unit,
    val onStop: () -> Unit,
    val onResume: () -> Unit,
    val onDismissMessages: () -> Unit,
    val onCompact: () -> Unit,
    val onOpenBrowser: () -> Unit,
    val onContinueImported: () -> Unit,
    val onAnswer: (String, Boolean) -> Unit,
    val onRemember: (String, dev.locus.core.agent.ApprovalAnswer) -> Unit,
    val onDenyWithReason: ((String, String) -> Unit)?,
    val onAnswerQuestion: (String, dev.locus.core.agent.tools.QuestionAnswer) -> Unit,
    val onAttach: (List<android.net.Uri>) -> kotlinx.coroutines.Deferred<Int>,
    val onRemoveAttachment: (Part.Attachment) -> Unit,
    val onRemovePick: () -> Unit,
    val onVoiceMode: (() -> Unit)?,
    val controls: ChatControlActions,
    val queue: QueueActions,
    val branches: BranchActions,
    val asideActions: AsideActions,
    val heatActions: HeatActions,
    val workflows: WorkflowActions,
    val aside: dev.locus.core.data.agent.SideThread?,
    val heatServices: List<String>,
    val prompts: ComposerPrompts?,
    val composerTools: ChatComposerTools = ChatComposerTools(),
    val agents: AgentPickerData? = null,
    val agentActions: ((draft: () -> String, clear: () -> Unit) -> AgentPickActions)? = null,
)

/** The `@` list for a chat: the project's folder in a project chat, else the workspace, where its file tools look. */
@Composable
private fun rememberChatMentions(conversationId: String, project: dev.locus.core.model.Project?): ComposerMentions {
    val scope = project?.let { p -> dev.locus.core.model.ChatScopeSpec(p.id, p.folder, p.memoryScope) }
    return rememberComposerMentions(hiltViewModel<ComposerMentionsViewModel>(key = "mentions-$conversationId"), scope)
}

/** What the chat's composer needs for `@` and the built-in `/` commands (docs/design/saved-prompts.md). */
internal class ChatComposerTools(
    val mentions: ComposerMentions? = null,
    val inProject: Boolean = false,
    /** For `/diff`'s sheet: the changes cards' diffs and Undo. */
    val changes: ChangeActions = ChangeActions(),
    /** For `/rewind`: Rewind here's confirm sheet. */
    val history: HistoryActions = HistoryActions(),
)

/**
 * The built-in `/` commands this chat offers now ([SlashCommands.available]) and what the ones that act do;
 * `/diff`'s sheet is drawn here while open.
 */
@Composable
private fun rememberChatCommands(state: ChatUiState, dock: DockActions): ComposerCommands {
    val tools = dock.composerTools
    var changesOpen by rememberSaveable { mutableStateOf(false) }
    val changeCards = remember(state.items) { state.items.filterIsInstance<ChatItem.Changes>() }
    val running = state.run.running
    val rewindTo = remember(state.items, state.messageActions, running) {
        SlashCommands.rewindTarget(state.items, state.messageActions, running).takeIf { state.importedFrom == null }
    }
    val context = CommandContext(
        inProject = tools.inProject,
        hasChanges = changeCards.isNotEmpty(),
        rewindTo = rewindTo,
        canSummarise = !running && state.items.size >= 4,
    )
    if (changesOpen && changeCards.isNotEmpty()) ChatChangesSheet(changeCards, tools.changes, onDismiss = { changesOpen = false })
    return remember(context, tools, dock.onCompact) {
        ComposerCommands(SlashCommands.available(context)) { c ->
            when (c) {
                SlashCommand.DIFF -> changesOpen = true
                SlashCommand.REWIND -> context.rewindTo?.let(tools.history.prepareRewind)
                SlashCommand.SUMMARISE -> dock.onCompact()
                // The others only fill the box (LocusComposer).
                SlashCommand.REVIEW, SlashCommand.TEST, SlashCommand.INIT -> Unit
            }
        }
    }
}

/** The sheets that hold a message before it goes, and what a temporary chat means. */
@Composable
private fun HeldSendSheets(
    ui: ChatScreenState,
    sendWarning: SendWarning?,
    warningActions: SendWarningActions,
    heatHold: HeatHold?,
    heatActions: HeatActions,
    compareConfirm: CompareConfirm?,
    planRunConfirm: PlanRunConfirm?,
    controls: ChatControlActions,
) {
    if (ui.temporarySheet) TemporarySheet(onDismiss = { ui.temporarySheet = false })
    if (sendWarning != null) {
        SendWarningDialog(
            sendWarning,
            onSwitch = warningActions.switchAndSend,
            onSendAnyway = warningActions.sendAnyway,
            // Nothing was sent: the message goes back into the composer and the model sheet opens, so the
            // user picks a model and sends again.
            onChooseModel = {
                ui.restore(sendWarning.text)
                warningActions.dismiss()
                ui.sheet = ControlSheet.Model
            },
            // Nothing was sent: the message goes back into the composer.
            onCancel = {
                ui.restore(sendWarning.text)
                warningActions.dismiss()
            },
        )
    }
    if (heatHold != null) {
        HeatHoldSheet(
            heatHold,
            onLight = heatActions.light,
            onSendAnyway = heatActions.sendAnyway,
            // Nothing was sent: the message goes back into the composer, to send once the phone cools.
            onNotNow = {
                ui.restore(heatHold.text)
                heatActions.dismiss()
            },
        )
    }
    if (compareConfirm != null) {
        CompareConfirmSheet(
            compareConfirm,
            onSend = controls.confirmCompare,
            // Nothing was sent: the message goes back into the composer.
            onCancel = {
                ui.restore(compareConfirm.text)
                controls.dismissCompare()
            },
        )
    }
    // Nothing ran: the plan still waits, with its model still picked.
    if (planRunConfirm != null) PlanRunConfirmSheet(planRunConfirm, onRun = controls.confirmPlanRun, onCancel = controls.dismissPlanRun)
}

/** Rewind here and Summarise from here (docs/design/rewind.md): the confirm sheets and the summary editor. */
@Composable
private fun HistorySheets(state: ChatUiState, ui: ChatScreenState, rewindPreview: dev.locus.core.data.agent.RewindPreview?, history: HistoryActions) {
    rewindPreview?.let { preview ->
        RewindSheet(
            preview,
            onConfirm = {
                history.confirmRewind { draft ->
                    // A user message rewound to goes back into the composer, as Edit would put it there.
                    ui.editing = null
                    ui.editingQueued = null
                    ui.text = draft
                }
            },
            onDismiss = history.dismissRewind,
        )
    }
    SummariseFromSheet(state, ui, history)
    SummaryDraftEditor(state, ui, history)
    CheckpointSummaryEditor(state, ui, history)
}

/** Summarise from here's sheet, while it's still offered for its message. */
@Composable
private fun SummariseFromSheet(state: ChatUiState, ui: ChatScreenState, history: HistoryActions) {
    // No longer offered (a run started, the chat moved on): the sheet closes.
    val summariseActions = ui.summariseFrom?.let { state.messageActions[it] }?.takeIf { it.summarise == null && !state.run.running }
    LaunchedEffect(ui.summariseFrom, summariseActions, state.loading) { if (summariseActions == null && !state.loading) ui.summariseFrom = null }
    ui.summariseFrom?.let { id ->
        summariseActions?.let { actions ->
            SummariseSheet(
                userMessage = state.items.any { it is ChatItem.User && it.key == id },
                count = actions.summariseCount,
                onConfirm = { instructions -> ui.summariseFrom = null; history.summariseFrom(id, instructions) },
                onDismiss = { ui.summariseFrom = null },
            )
        }
    }
}

/** A new summary draft opens its editor once; closing it leaves the draft as a card at the end of the chat. */
@Composable
private fun SummaryDraftEditor(state: ChatUiState, ui: ChatScreenState, history: HistoryActions) {
    val draftSummary = state.run.summaryDraft
    val draftKey = draftSummary?.let { "${it.messageId}:${it.text.hashCode()}" }
    LaunchedEffect(draftKey) {
        if (draftKey != null && draftKey != ui.reviewedDraft) {
            ui.reviewedDraft = draftKey
            ui.reviewing = true
        }
    }
    if (draftSummary != null && ui.reviewing) {
        SummaryEditorSheet(
            initial = draftSummary.text,
            count = draftSummary.replaced,
            review = true,
            onSave = { ui.reviewing = false; history.useSummary(it) },
            onDismiss = { ui.reviewing = false },
            onDiscard = { ui.reviewing = false; history.discardSummary() },
        )
    }
}

/** A checkpoint's summary in the editor, only while the model hasn't read it: the sheet closes once that changes. */
@Composable
private fun CheckpointSummaryEditor(state: ChatUiState, ui: ChatScreenState, history: HistoryActions) {
    val editedCheckpoint = ui.editingSummary?.takeIf { it == state.editableCheckpoint && !state.run.running }
        ?.let { id -> state.items.firstOrNull { it.key == id } as? ChatItem.Checkpoint }
    LaunchedEffect(ui.editingSummary, editedCheckpoint, state.loading) { if (editedCheckpoint == null && !state.loading) ui.editingSummary = null }
    ui.editingSummary?.let { id ->
        editedCheckpoint?.let { checkpoint ->
            SummaryEditorSheet(
                initial = checkpoint.summary,
                count = checkpoint.replaced,
                review = false,
                onSave = { ui.editingSummary = null; history.editSummary(id, it) },
                onDismiss = { ui.editingSummary = null },
            )
        }
    }
}

/** Read aloud: one reply at a time; a new message (any run starting), voice mode or leaving the chat stops it. */
@Composable
private fun rememberChatReadAloud(running: Boolean, voiceActive: Boolean, rate: Float): ReadAloud {
    val readAloud = rememberReadAloud()
    LaunchedEffect(running) { if (running) readAloud.stop() }
    LaunchedEffect(voiceActive) { if (voiceActive) readAloud.stop() }
    readAloud.rate = rate
    return readAloud
}

/** The header's context breakdown, "What was sent", and an error's details. */
@Composable
private fun ChatInfoSheets(
    state: ChatUiState,
    ui: ChatScreenState,
    sent: SentState?,
    onCompact: () -> Unit,
    showSent: (String?) -> Unit,
    hideSent: () -> Unit,
) {
    if (ui.showTokens) {
        TokensSheet(
            state.tokens,
            state.provider,
            canCompact = !state.run.running && state.items.size >= 4,
            onCompact = { ui.showTokens = false; onCompact() },
            onShowSent = { ui.showTokens = false; showSent(null) },
            onDismiss = { ui.showTokens = false },
        )
    }
    sent?.let { WhatWasSentSheet(it, onDismiss = hideSent) }
    val failure = state.run.failure
    val failureMessage = state.run.error
    if (ui.showFailure && failure != null && failureMessage != null) {
        FailureDetailsSheet(failure, failureMessage, onDismiss = { ui.showFailure = false })
    }
}

/**
 * What the live bubble shows. The runner clears the streamed text as soon as the message is saved, but the
 * saved message reaches us a moment later through the database. Keep showing the streamed text until the
 * transcript changes (or briefly, if it was discarded by a retry), so the reply doesn't vanish and reappear.
 * A derived state (not read here) so per-delta changes only reach the composables that read it.
 */
@Composable
private fun rememberShownStream(items: List<ChatItem>, streamingText: () -> String): androidx.compose.runtime.State<String> {
    val held = remember { HeldStream() }
    val signature = rememberUpdatedState(items.size to items.lastOrNull()?.key)
    val expiredHold = remember { mutableStateOf<String?>(null) }
    val shownStream = remember {
        derivedStateOf {
            val live = streamingText()
            when {
                live.isNotEmpty() -> live.also { held.text = it; held.signature = signature.value }
                held.text.isNotEmpty() && held.signature == signature.value && expiredHold.value !== held.text -> held.text
                else -> "".also { held.text = "" }
            }
        }
    }
    val holding by remember { derivedStateOf { streamingText().isEmpty() && shownStream.value.isNotEmpty() } }
    LaunchedEffect(holding) {
        if (holding) {
            val text = held.text
            delay(1_500)
            expiredHold.value = text
        }
    }
    return shownStream
}

/** The transcript's turn in progress, and how the list follows it. */
private class LiveTranscript(
    /** What the live bubble shows ([rememberShownStream]). */
    val shown: androidx.compose.runtime.State<String>,
    val showLive: Boolean,
    val index: TranscriptIndex,
    val follower: TranscriptFollower,
)

@Composable
private fun rememberLiveTranscript(state: ChatUiState, listState: LazyListState, streamingText: () -> String, holdPosition: Boolean): LiveTranscript {
    val rows = state.rows
    val shownStream = rememberShownStream(state.items, streamingText)
    val hasStream by remember { derivedStateOf { shownStream.value.isNotEmpty() } }
    val showLive = state.run.running || hasStream
    // One pass over the transcript per change, not one per row (#321).
    val index = remember(state.items) { transcriptIndex(state.items) }
    val itemCount = rows.size + if (showLive) 1 else 0
    val follower = rememberTranscriptFollower(
        list = listState,
        ready = !state.loading && itemCount > 0,
        contentVersion = Triple(rows.size, showLive, state.run.activeTool),
        streamLength = { shownStream.value.length },
        lastUserKey = index.lastUserKey,
        holdPosition = holdPosition,
    )
    return LiveTranscript(shownStream, showLive, index, follower)
}

/**
 * The transcript's effects: bring a search result into view, wash it, stop editing a queued message that
 * went, and close a browser panel with nothing left to show.
 */
@Composable
private fun TranscriptEffects(state: ChatUiState, rows: List<TranscriptRow>, listState: LazyListState, ui: ChatScreenState, branches: BranchActions) {
    // Bring a search result's message into view: switch to its branch if it's on another one (once),
    // then scroll to its row and wash it briefly so the eye finds it.
    LaunchedEffect(ui.focus, rows, state.loading) {
        val target = ui.focus ?: return@LaunchedEffect
        if (state.loading) return@LaunchedEffect
        val index = rows.indexOfFirst { row -> row.containsKey(target) }
        when {
            index >= 0 -> {
                listState.scrollToItem(index)
                ui.flashKey = rows[index].key
                ui.focus = null
            }
            !ui.askedBranch -> { ui.askedBranch = true; branches.switchTo(target) }
            else -> ui.focus = null // not in this chat any more (deleted): just show the chat
        }
    }
    // Its own effect: clearing focus above restarts that one, which would cancel the wait.
    LaunchedEffect(ui.flashKey) {
        if (ui.flashKey != null) {
            delay(1_600)
            ui.flashKey = null
        }
    }
    // A queued message being edited was sent meanwhile: stop editing it.
    LaunchedEffect(ui.editingQueued, state.run.queued, state.loading) {
        val id = ui.editingQueued ?: return@LaunchedEffect
        if (!state.loading && state.run.queued.none { it.id == id }) ui.dropQueuedEdit()
    }
    val browsingNow = state.run.activeTool?.isBrowserTool() == true
    // Nothing to show any more (e.g. the app restarted, so no page is open): close the browser panel.
    LaunchedEffect(state.browserHasPage, browsingNow) {
        if (ui.panel == LivePanelKind.Browser && !state.browserHasPage && !browsingNow) ui.panel = null
    }
}

/** A receipt's links: its files and checks scroll to their cards (and wash them briefly); approvals open Activity. */
@Composable
private fun rememberReceiptActions(
    listState: LazyListState,
    rows: List<TranscriptRow>,
    scope: kotlinx.coroutines.CoroutineScope,
    ui: ChatScreenState,
    workflows: WorkflowActions,
    onOpenActivity: (dev.locus.core.model.TaskActivityFilter) -> Unit,
): ReceiptActions {
    val currentRows by rememberUpdatedState(rows)
    return remember(listState, onOpenActivity, workflows) {
        ReceiptActions(
            saveWorkflow = workflows.saveFromTask,
            showCard = { key ->
                val index = currentRows.indexOfFirst { it.containsKey(key) }
                if (index >= 0) {
                    scope.launch { listState.animateScrollToItem(index) }
                    ui.flashKey = currentRows[index].key
                }
            },
            openActivity = onOpenActivity,
        )
    }
}

/**
 * The header. The model is shown (and changed) in the composer's bar, so it has just the title, and under
 * it the chat's project (and where its commands run); then the meters, the lock and Share.
 */
@Composable
private fun ChatTopBar(
    state: ChatUiState,
    ui: ChatScreenState,
    slots: ChatHeaderSlots,
    onBack: () -> Unit,
    onSaveExport: suspend (name: String, file: java.io.File) -> String,
) {
    // The task's spend toward its budget, while one is set and the task runs. Tap for its use
    // and limits (changes there apply to the next task). Then the context in use.
    val budgetMeter = state.run.budget?.takeIf { state.run.running }
    val meters: (@Composable () -> Unit)? = if (budgetMeter != null || state.tokens.context > 0) {
        {
            budgetMeter?.let { BudgetMeterChip(it, paused = state.run.budgetPause != null, onClick = { ui.sheet = ControlSheet.Budget }) }
            if (state.tokens.context > 0) ContextMeter(state.tokens, onClick = { ui.showTokens = true })
        }
    } else {
        null
    }
    // At a large font the meters move under the title, so the title keeps the width.
    val metersBelow = meters != null && largeFont()
    // A temporary chat says so under its title, where a project chip would be (it's never in one).
    val titleHeader: (@Composable () -> Unit)? = when {
        state.importedFrom != null -> ({ ImportedMarker(state.importedFrom) })
        state.controls.temporary -> ({ TemporaryMarker(onClick = { ui.temporarySheet = true }) })
        else -> slots.projectHeader
    }
    // Other chats waiting for the user sit under the title, on the bar's own background so the transcript doesn't show through.
    Surface(color = MaterialTheme.colorScheme.background) { Column {
    LocusTopBar(
        state.title,
        onBack = onBack,
        status = if (metersBelow) {
            {
                Column {
                    titleHeader?.invoke()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) { meters?.invoke() }
                }
            }
        } else {
            titleHeader
        },
        actions = {
            if (!metersBelow) meters?.invoke()
            slots.lockButton?.invoke()
            // Nothing to share until the chat has a message.
            if (state.items.isNotEmpty()) ShareChatButton(state.title, state.createdAt, state.items, onSaveExport)
        },
    )
    WaitingChatsSlot(slots.waiting, slots.onOpenWaiting, Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xs))
    } }
}

/** Under the header: a new chat's suggestions, or the transcript, optionally beside a live view: above it on phones, beside it on wide screens. */
@Composable
private fun ChatBody(
    padding: PaddingValues,
    state: ChatUiState,
    ui: ChatScreenState,
    host: LivePanelHost,
    content: TranscriptContent,
    actions: TranscriptActions,
    /** Opens the starter prompts from a new chat's suggestions; null where prompts aren't offered. */
    onStarters: (() -> Unit)? = null,
) {
    val emptyChat = !state.loading && state.items.isEmpty()
    if (emptyChat && !state.run.running && ui.panel == null) {
        Suggestions(Modifier.padding(padding), onPick = { ui.text = it }, temporary = state.controls.temporary, onStarters = onStarters)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= ChatSizes.wideLayout
        val panelHeight = maxHeight * 0.42f
        val openPanel = ui.panel
        when {
            openPanel == null -> Transcript(padding.calculateTopPadding(), padding.calculateBottomPadding(), state, ui, content, actions, Modifier.fillMaxSize())
            wide -> Row(Modifier.fillMaxSize()) {
                Transcript(padding.calculateTopPadding(), padding.calculateBottomPadding(), state, ui, content, actions, Modifier.weight(1f).fillMaxHeight())
                LivePanel(
                    openPanel, state, onClose = { ui.panel = null }, onOpenBrowser = host.onOpenBrowser, onOpenTerminal = host.onOpenTerminal, browserView = host.browserView,
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding(), end = Spacing.lg),
                )
            }
            else -> Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                LivePanel(
                    openPanel, state, onClose = { ui.panel = null }, onOpenBrowser = host.onOpenBrowser, onOpenTerminal = host.onOpenTerminal, browserView = host.browserView,
                    modifier = Modifier.fillMaxWidth().height(panelHeight).padding(horizontal = Spacing.lg),
                )
                Transcript(0.dp, padding.calculateBottomPadding(), state, ui, content, actions, Modifier.weight(1f))
            }
        }
    }
}

/** The transcript list; [top] and [bottom] keep its ends clear of the header and the dock. */
@Composable
private fun Transcript(
    top: androidx.compose.ui.unit.Dp,
    bottom: androidx.compose.ui.unit.Dp,
    state: ChatUiState,
    ui: ChatScreenState,
    content: TranscriptContent,
    actions: TranscriptActions,
    modifier: Modifier = Modifier,
) {
    // A plan's Edit starts the reply that changes it (#319).
    val planChangePrefix = stringResource(R.string.chat_screen_plan_change_prefix)
    // Links in the transcript ask first when they could carry data out (LinkGuard); a reply sets its own taint.
    androidx.compose.runtime.CompositionLocalProvider(LocalLinkContext provides state.links) {
    Box(modifier) {
        LazyColumn(
            state = content.list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.lg,
                end = Spacing.lg,
                top = top + Spacing.sm,
                // The dock's height already includes its fade (DockFade), which is the gap above it.
                bottom = bottom,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            items(content.rows, key = { it.key }, contentType = { it.contentType }) { row ->
                // Replies swap in for the streamed turn in the same frame: no fade, so nothing flashes.
                val swap = row is TranscriptRow.Single && row.item is ChatItem.Assistant
                val wash by androidx.compose.animation.animateColorAsState(
                    if (row.key == ui.flashKey) Tone.Brand.container() else androidx.compose.ui.graphics.Color.Transparent,
                    label = "search result",
                )
                Box(
                    (if (swap) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier.animateItem())
                        .background(wash, MaterialTheme.shapes.large),
                ) {
                    when (row) {
                        is TranscriptRow.Single -> TranscriptItem(row.item, state, ui, content.index, actions, planChangePrefix)
                        is TranscriptRow.Steps -> StepsGroup(row.steps, activeTool = state.run.activeTool)
                    }
                }
            }
            // After a rewind: the later messages are one tap away, on their branch.
            if (state.laterBranch != null && !state.run.running) item(key = "later-branch", contentType = "later-branch") {
                Box(Modifier.animateItem()) { LaterBranchRow(onShow = { state.laterBranch?.let(actions.branches.switchTo) }) }
            }
            // A summary waiting for review: used only when the user says so.
            state.run.summaryDraft?.let { d ->
                if (!state.run.running) item(key = "summary-draft", contentType = "summary-draft") {
                    Box(Modifier.animateItem()) { PendingSummaryCard(d, onReview = { ui.reviewing = true }, onDiscard = actions.history.discardSummary) }
                }
            }
            if (content.showLive) item(key = "live", contentType = "live") {
                Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { LiveTurn(state, streamed = content.streamed, reasoning = content.reasoning) }
            }
            // Sent while the agent works: they join the chat at its next step (or start the next turn).
            items(state.run.queued, key = { "queued:${it.id}" }, contentType = { "queued" }) { queued ->
                Box(Modifier.animateItem()) {
                    QueuedBubble(
                        queued,
                        running = state.run.running,
                        editing = ui.editingQueued == queued.id,
                        onEdit = { ui.beginEdit(queued.text); ui.editing = null; ui.editingQueued = queued.id },
                        onCancel = {
                            if (ui.editingQueued == queued.id) ui.endEdit()
                            actions.queue.cancel(queued.id)
                        },
                    )
                }
            }
        }
    }
    }
}

/** One message's row: the ones with actions here, the rest as cards. */
@Composable
private fun TranscriptItem(
    item: ChatItem,
    state: ChatUiState,
    ui: ChatScreenState,
    index: TranscriptIndex,
    actions: TranscriptActions,
    planChangePrefix: String,
) {
    when (item) {
        is ChatItem.User -> UserRow(item, state, ui, actions)
        is ChatItem.Assistant -> AssistantRow(item, state, ui, index, actions)
        is ChatItem.TurnEnd -> if (!state.run.running && state.importedFrom == null) TurnEndRow(item.turn, onRegenerate = actions.branches.regenerate, onSwitch = actions.branches.switchTo)
        is ChatItem.Checkpoint -> CheckpointCard(
            item,
            onEdit = { ui.editingSummary = item.key }.takeIf { state.editableCheckpoint == item.key && !state.run.running },
        )
        is ChatItem.Plan -> PlanRow(item, state, ui, actions.controls, planChangePrefix)
        else -> TranscriptCard(item, state.run.activeTool, actions)
    }
}

/** A user message, with Edit, its branches and its history menu. */
@Composable
private fun UserRow(item: ChatItem.User, state: ChatUiState, ui: ChatScreenState, actions: TranscriptActions) {
    UserBubble(
        item.text, item.attachments,
        picked = item.picked,
        onEdit = { ui.beginEdit(item.text); ui.editingQueued = null; ui.editing = item.key },
        planMode = item.planMode,
        midTask = item.midTask,
        branch = item.branch,
        // Branch actions wait while the agent works: a run continues the branch it started on.
        branchEnabled = !state.run.running,
        onSwitch = actions.branches.switchTo,
        onFork = { actions.branches.fork(item.key, true) },
        historyMenu = { close ->
            HistoryMenuItems(
                state.messageActions[item.key] ?: MessageActions(),
                running = state.run.running,
                onRewind = { close(); actions.history.prepareRewind(item.key) },
                onSummarise = { close(); ui.summariseFrom = item.key },
            )
        },
        archive = state.importedFrom != null,
    )
}

/** A reply with text: its usage, receipt, branches, history menu, Read aloud and "What was sent". */
@Composable
private fun AssistantRow(item: ChatItem.Assistant, state: ChatUiState, ui: ChatScreenState, index: TranscriptIndex, actions: TranscriptActions) {
    if (item.text.isBlank()) return
    androidx.compose.runtime.CompositionLocalProvider(
        LocalLinkContext provides state.links.copy(outsideContent = item.outsideContent),
    ) {
        AssistantText(
            item.text, item.usage,
            model = item.model?.takeIf { item.turn?.branch != null },
            compare = item.compare,
            onKeep = { item.compare?.let { c -> item.model?.let { m -> actions.controls.keepAnswer(c.userMessageId, m) } } },
            receipt = item.receipt,
            receiptActions = actions.receipts,
            speed = item.speed,
            fallbackNote = item.fallbackNote,
            turn = item.turn,
            branchEnabled = !state.run.running,
            onRegenerate = actions.branches.regenerate,
            onSwitch = actions.branches.switchTo,
            onFork = { actions.branches.fork(item.key, false) },
            historyMenu = { close ->
                HistoryMenuItems(
                    state.messageActions[item.key] ?: MessageActions(),
                    running = state.run.running,
                    onRewind = { close(); actions.history.prepareRewind(item.key) },
                    onSummarise = { close(); ui.summariseFrom = item.key },
                )
            },
            archive = state.importedFrom != null,
            onWhatWasSent = { actions.showSent(item.key) },
            whatWasSentKept = { actions.sentKept(item.key) },
            reading = actions.readAloud.reading == item.key,
            onReadAloud = { actions.readAloud.toggle(item.key, item.text) },
            // The task this reply belongs to: the first receipt after it (a finished task has one).
            onSaveWorkflow = actions.workflows.saveFromTask?.let { save ->
                index.taskByReply[item.key]?.let { id -> { save(id) } }
            },
        )
    }
}

/** A plan and its Approve, Edit, Cancel and Run with. */
@Composable
private fun PlanRow(item: ChatItem.Plan, state: ChatUiState, ui: ChatScreenState, controls: ChatControlActions, planChangePrefix: String) {
    PlanCard(
        item,
        actionable = item.status == PlanStatus.Waiting && item.key !in ui.cancelledPlans && state.pendingApproval == null,
        onApprove = controls.approvePlan,
        // Only into an empty composer: a draft is never replaced (#319).
        onEdit = { if (ui.text.isBlank()) ui.text = "$planChangePrefix " },
        onCancel = { ui.cancelledPlans = ui.cancelledPlans + item.key; controls.cancelPlan() },
        // Plan mode's "Run with" (docs/design/plan-run.md): an imported archive runs nothing.
        chatModel = state.controls.model,
        runWith = state.controls.planRun,
        onRunWith = { ui.sheet = ControlSheet.PlanRun }.takeIf { state.importedFrom == null },
    )
}

/** The rows that only show what happened: thoughts, steps, sent files, drafts, changes and receipts. */
@Composable
private fun TranscriptCard(item: ChatItem, activeTool: String?, actions: TranscriptActions) {
    when (item) {
        is ChatItem.Thought -> if (item.inSteps) StepsGroup(listOf(item), activeTool = activeTool) else ThoughtRow(item)
        is ChatItem.ToolCall, is ChatItem.Note, is ChatItem.Verification -> StepsGroup(listOf(item), activeTool = activeTool)
        is ChatItem.SentFile -> SentFileCard(item)
        is ChatItem.ProviderDraft -> ProviderDraftCard(item)
        is ChatItem.Noted -> NotedRows(item, actions.noted)
        is ChatItem.Changes -> ChangesCard(item, actions.changes)
        is ChatItem.Receipt -> if (!item.attached) ReceiptLine(item, actions.receipts)
        else -> Unit
    }
}

/**
 * Under the transcript: one solid band under the composer and what's docked to it, with a short fade
 * above, so the transcript never shows through the gaps between cards. The transcript gets the band's
 * height as bottom padding, so its last item ends above it. An imported archive has no composer: a
 * read-only band and "Continue in Locus" instead.
 */
@Composable
private fun ChatDock(
    state: ChatUiState,
    ui: ChatScreenState,
    follower: TranscriptFollower,
    index: TranscriptIndex,
    dock: DockActions,
    onJumpToLatest: () -> Unit,
) {
    val imported = state.importedFrom
    if (imported != null) {
        ImportedDock(imported, state.createdAt, dock.onContinueImported)
        return
    }
    FloatingLayer { BottomDock { Column(Modifier.navigationBarsPadding().imePadding()) {
        // Jump to latest has its own spot at the band's top edge, at the end, so it never covers a card.
        AnimatedVisibility(
            visible = follower.hasUnseen && !follower.following,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg), horizontalArrangement = Arrangement.End) {
                JumpToLatest(onClick = onJumpToLatest)
            }
        }
        DockCards(state, ui, dock)
        ChatComposer(state, ui, index, dock)
    } } }
}

/** The cards above the composer: the run's banners, edits, approvals and questions, then follow-ups. */
@Composable
private fun DockCards(state: ChatUiState, ui: ChatScreenState, dock: DockActions) {
    val bannerModifier = dockBannerModifier()
    // The cards above the composer scroll within at most ~45% of what the keyboard leaves, so
    // on a small phone they can't push the text box off screen.
    val imeHeight = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
    // While an approval or a question waits, the transcript matters less than answering it: the cards
    // get more of the height, and the card scrolls its own buttons into view (a large font).
    val waiting = state.pendingApproval != null || state.pendingQuestion != null
    val cardsMax = (LocalConfiguration.current.screenHeightDp.dp - imeHeight) * if (waiting) 0.6f else 0.45f
    Column(Modifier.heightIn(max = cardsMax).verticalScroll(rememberScrollState())) {
        RunBanners(state, ui, dock)
        state.browserHandoff?.let {
            Banner(it, Tone.Caution, bannerModifier, title = stringResource(R.string.chat_screen_browser_title)) { Button(onClick = dock.onOpenBrowser) { Text(stringResource(R.string.chat_screen_open)) } }
        }
        EditingBanners(ui)
        ReviewerBlockChips(state.run.reviewerBlocks, dock.controls.runAnyway, dock.controls.dismissReviewerBlock, bannerModifier)
        state.run.budgetPause?.let { pause -> BudgetPauseCard(pause, state.run.budget, dock.controls.answerBudget, bannerModifier) }
        state.pendingApproval?.let { ApprovalCard(it, dock.onAnswer, dock.onRemember, bannerModifier, onDenyWithReason = dock.onDenyWithReason, diffHighlighter = ChatDiffHighlighter) }
        state.pendingQuestion?.let { QuestionCard(it, dock.onAnswerQuestion, bannerModifier) }
        dock.aside?.takeIf { it.open }?.let { thread ->
            SideQuestionCard(thread, running = state.run.running, onDismiss = dock.asideActions.dismiss, onClear = dock.asideActions.clear, modifier = bannerModifier)
        }
        if (dock.heatServices.isNotEmpty()) HeatServicesBanner(dock.heatServices, dock.heatActions, bannerModifier)
        // Side jobs held for heat or battery saver: say so, and let the user run them now.
        state.run.paused?.takeIf { !state.run.running }?.let { PausedChip(it, dock.heatActions.runDeferred) }
        // Follow-ups after a reply. They go as soon as the user types, sends or the agent runs, and
        // slide in and out rather than jumping the dock.
        FollowUps(
            state.run.suggestions,
            visible = !state.run.running && state.pendingApproval == null && state.pendingQuestion == null && ui.text.isBlank(),
            onPick = { dock.onSend(it) },
        )
    }
}

/** The run's banners: stopped with queued messages, an error or notice, unsent messages, or no reply. */
@Composable
private fun RunBanners(state: ChatUiState, ui: ChatScreenState, dock: DockActions) {
    val bannerModifier = dockBannerModifier()
    // After an error or an interrupted run, the transcript is intact: run the model again from where it ends.
    val canResume = !state.run.running && (state.run.interrupted || state.run.error != null)
    val failureActions = FailureActions(
        onDetails = { ui.showFailure = true },
        onCompact = dock.onCompact.takeIf { !state.run.running && state.items.size >= 4 },
        onSwitchModel = { ui.sheet = ControlSheet.Model },
    )
    // Queued messages that weren't sent (Stop, an error, or Locus closed): send them now or drop them.
    val unsent = if (state.run.running) 0 else state.run.queued.size
    val discardQueued = {
        if (ui.editingQueued != null) ui.endEdit()
        dock.queue.discard()
    }
    if (canResume && unsent > 0) {
        StoppedWithQueuedBanner(state.run, unsent, failureActions, discardQueued, dock.onResume, bannerModifier)
    } else {
        MessagesBanner(
            state.run.error,
            runNotice(LocalResources.current, state.run),
            dock.onDismissMessages,
            bannerModifier,
            onContinue = if (canResume) dock.onResume else null,
            continueLabel = stringResource(if (state.run.error != null) R.string.chat_screen_try_again else R.string.chat_screen_continue),
            failure = state.run.failure,
            failureActions = failureActions,
            errorNote = state.run.errorNote,
        )
        if (unsent > 0) {
            Banner(pluralStringResource(R.plurals.chat_screen_queued_not_sent, unsent, unsent), Tone.Brand, bannerModifier, actionsBelow = true) {
                TextButton(onClick = discardQueued) { Text(stringResource(R.string.chat_screen_discard)) }
                TextButton(onClick = dock.onResume) { Text(stringResource(R.string.chat_screen_send)) }
            }
        }
    }
    NoReplyBanner(state, canResume, dock.onResume, bannerModifier)
}

/**
 * The chat ends on the user's message with nothing running (the error was dismissed, or the reply never
 * came): offer to run it again, e.g. after switching to another model.
 */
@Composable
private fun NoReplyBanner(state: ChatUiState, canResume: Boolean, onResume: () -> Unit, modifier: Modifier = Modifier) {
    if (!canResume && !state.run.running && state.run.notice == null && state.run.queued.isEmpty() && state.items.lastOrNull() is ChatItem.User) {
        Banner(stringResource(R.string.chat_screen_no_reply), Tone.Neutral, modifier) { TextButton(onClick = onResume) { Text(stringResource(R.string.chat_screen_run_again)) } }
    }
}

/** The cards' padding in the dock above the composer. */
private fun dockBannerModifier(): Modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs)

/** One banner for a stopped run with queued messages: Continue runs the chat again and sends them with it. */
@Composable
private fun StoppedWithQueuedBanner(
    run: dev.locus.core.data.agent.RunState,
    unsent: Int,
    failureActions: FailureActions,
    onDiscard: () -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Banner(
        stoppedWithQueuedText(LocalResources.current, run.error?.let { runErrorInWords(LocalResources.current, it, run.failure, run.errorNote, inWords = false) }, unsent),
        if (run.error != null) Tone.Critical else Tone.Brand,
        modifier,
        actionsBelow = true,
    ) {
        SettingsActionFor(run.error)
        if (run.failure != null && run.error != null) TextButton(onClick = failureActions.onDetails) { Text(stringResource(R.string.chat_screen_details)) }
        TextButton(onClick = onDiscard) { Text(stringResource(R.string.chat_screen_discard)) }
        TextButton(onClick = onResume) { Text(stringResource(R.string.chat_screen_continue)) }
    }
}

/** A message, or a queued one, being edited in the composer: say so, with a way out. */
@Composable
private fun EditingBanners(ui: ChatScreenState) {
    val bannerModifier = dockBannerModifier()
    ui.editing?.let {
        Banner(
            stringResource(R.string.chat_screen_editing_body),
            Tone.Brand,
            bannerModifier,
            title = stringResource(R.string.chat_screen_editing_title),
        ) {
            IconButton(onClick = ui::endEdit) { Icon(LocusIcons.Close, contentDescription = stringResource(R.string.chat_screen_stop_editing)) }
        }
    }
    ui.editingQueued?.let {
        Banner(stringResource(R.string.chat_screen_editing_queued_body), Tone.Brand, bannerModifier, title = stringResource(R.string.chat_screen_editing_queued_title)) {
            IconButton(onClick = ui::endEdit) { Icon(LocusIcons.Close, contentDescription = stringResource(R.string.chat_screen_stop_editing)) }
        }
    }
}

/** Linux services running while the phone is critically hot: the body says so; the title says what to do. The actions wrap at a large font. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun HeatServicesBanner(services: List<String>, heatActions: HeatActions, modifier: Modifier = Modifier) {
    Banner(dev.locus.core.data.device.LinuxHeatAdvice.messageText(services).asString(), Tone.Caution, modifier, title = stringResource(R.string.chat_screen_cool_title), actionsBelow = true) {
        androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = heatActions.dismissServices) { Text(stringResource(R.string.chat_screen_not_now)) }
            TextButton(onClick = heatActions.stopServices) { Text(stringResource(R.string.chat_screen_stop_services)) }
        }
    }
}

/** The composer, with its controls, the live panels' toggles and the current turn's checklist. */
@Composable
private fun ChatComposer(state: ChatUiState, ui: ChatScreenState, index: TranscriptIndex, dock: DockActions) {
    val controls = dock.controls
    val commands = rememberChatCommands(state, dock)
    LocusComposer(
        text = ui.text,
        onTextChange = { ui.text = it },
        settings = ComposerSettings(
            state.provider, state.providers, state.controls, state.connectors, state.picker,
            taskMeter = state.run.budget?.takeIf { state.run.running },
            agents = dock.agents,
        ),
        actions = remember(controls, dock.onAttach, dock.onRemoveAttachment, dock.onRemovePick, dock.onCompact, dock.workflows, dock.onVoiceMode, dock.agentActions) {
            ComposerActions(
                setModel = controls.setModel,
                prepareModels = controls.prepareModels,
                toggleFavorite = controls.toggleFavorite,
                changeModels = controls.changeModels,
                reloadModels = controls.reloadModels,
                setDefaultProvider = controls.setDefaultProvider,
                setEffort = controls.setEffort,
                setPlanMode = controls.setPlanMode,
                setToolEnabled = controls.setToolEnabled,
                setBudget = controls.setBudget,
                setMode = controls.setMode,
                onAttach = dock.onAttach,
                onRemoveAttachment = dock.onRemoveAttachment,
                onRemovePick = dock.onRemovePick,
                onCompact = dock.onCompact,
                onWorkflows = dock.workflows.pick,
                onVoiceMode = dock.onVoiceMode,
                setCompare = controls.setCompare,
                setPlanRun = controls.setPlanRun,
                agents = dock.agentActions?.invoke({ ui.text }, { ui.text = "" }),
            )
        },
        sheet = ui.sheet,
        onSheet = { ui.sheet = it },
        // The live panels' toggles, at the composer's top right while the chat has something in them.
        panels = composerPanels(state, ui, index),
        attachments = state.pendingAttachments,
        picked = state.pendingPick?.let { p -> if (p.host.isBlank()) p.label else "${p.label} · ${p.host}" },
        running = state.run.running,
        // While the agent works the box stays open: a message queues for its next step, even with an
        // approval waiting. A background helper waiting for approval must not lock the user out either.
        enabled = state.run.running || state.pendingApproval.let { it == null || it.origin != null },
        // A typed message answers the agent's open question.
        answering = state.pendingQuestion != null,
        canCompact = !state.run.running && state.items.size >= 4,
        aside = ui.asideOn,
        onAsideChange = { ui.asideOn = it },
        onSend = { ui.send(dock.asideActions, dock.queue, dock.branches, canBranch = !state.run.running, onSend = dock.onSend) },
        onStop = dock.onStop,
        // The current turn's checklist, while there's something left to do or it's being worked
        // on: one slim row in the composer's top edge rather than a card floating above it.
        prompts = dock.prompts,
        mentions = dock.composerTools.mentions,
        commands = commands,
        dock = state.todos?.takeIf { todos -> state.run.running || todos.any { it.status != dev.locus.core.model.TodoStatus.COMPLETED } }?.let { todos ->
            { ChecklistStrip(todos, running = state.run.running) }
        },
    )
}

/**
 * The live panels' toggles. A panel button shows only when its panel has something to show: commands
 * this chat ran (or one running now), and a page actually open in the browser that this chat used (or
 * browsing now). An open panel keeps its button so it can be closed.
 */
@Composable
private fun composerPanels(state: ChatUiState, ui: ChatScreenState, index: TranscriptIndex): List<ComposerPanel> {
    val activeTool = state.run.activeTool
    val toggles = remember(index, activeTool, state.browserHasPage, ui.panel) {
        panelToggles(index, activeTool, state.browserHasPage, ui.panel)
    }
    return listOfNotNull(
        ComposerPanel(
            LocusIcons.Terminal, stringResource(R.string.chat_screen_terminal),
            open = ui.panel == LivePanelKind.Terminal,
            live = activeTool in TERMINAL_TOOLS,
            onToggle = { ui.togglePanel(LivePanelKind.Terminal) },
        ).takeIf { toggles.terminal },
        ComposerPanel(
            LocusIcons.Globe, stringResource(R.string.chat_screen_browser),
            open = ui.panel == LivePanelKind.Browser,
            live = activeTool?.isBrowserTool() == true,
            onToggle = { ui.togglePanel(LivePanelKind.Browser) },
        ).takeIf { toggles.browser },
    )
}

/** Side questions (`/btw`): ask (or reopen), close the card, forget them. */
internal class AsideActions(
    val ask: (SideCommand) -> Unit = {},
    val dismiss: () -> Unit = {},
    val clear: () -> Unit = {},
)

/** A queued message's actions (steer and queue). */
internal class QueueActions(
    val edit: (id: String, text: String) -> Unit = { _, _ -> },
    val cancel: (id: String) -> Unit = {},
    val discard: () -> Unit = {},
)

/** Callbacks for branches: regenerate (from a message id), edit, switch to a sibling, fork (message id, is a user message). */
internal class BranchActions(
    val regenerate: (String) -> Unit = {},
    /** False when the edit wasn't started (the chat was busy); the composer keeps it (#339). */
    val edit: (messageId: String, text: String) -> Boolean = { _, _ -> true },
    val switchTo: (String) -> Unit = {},
    val fork: (messageId: String, userMessage: Boolean) -> Unit = { _, _ -> },
)

/** Rewind here and Summarise from here (docs/design/rewind.md): the menus' entries, their sheets and the summary editor. */
internal class HistoryActions(
    val prepareRewind: (messageId: String) -> Unit = {},
    /** Confirms the open rewind; a user message's text comes back for the composer. */
    val confirmRewind: (onDraft: (String) -> Unit) -> Unit = {},
    val dismissRewind: () -> Unit = {},
    val summariseFrom: (messageId: String, instructions: String) -> Unit = { _, _ -> },
    val useSummary: (String) -> Unit = {},
    val discardSummary: () -> Unit = {},
    val editSummary: (checkpointId: String, text: String) -> Unit = { _, _ -> },
)

/** Callbacks for the composer's controls and the plan card. */
internal class ChatControlActions(
    val setModel: (providerId: String, model: String?) -> Unit = { _, _ -> },
    val prepareModels: () -> Unit = {},
    val toggleFavorite: (dev.locus.core.model.ModelRef) -> Unit = {},
    val changeModels: (providerId: String, dev.locus.core.model.PickerChange) -> Unit = { _, _ -> },
    val reloadModels: (providerId: String) -> Unit = {},
    /** New chats start on this provider (a model row's long press, on its default model). */
    val setDefaultProvider: (providerId: String) -> Unit = {},
    val setEffort: (dev.locus.core.model.Effort?) -> Unit = {},
    val setPlanMode: (Boolean) -> Unit = {},
    val setToolEnabled: (key: String, enabled: Boolean) -> Unit = { _, _ -> },
    val setBudget: (dev.locus.core.model.TaskBudget?) -> Unit = {},
    /** Continue (true) or Stop (false) at a budget pause. */
    val answerBudget: (Boolean) -> Unit = {},
    val setMode: (dev.locus.core.model.ChatMode) -> Unit = {},
    val approvePlan: () -> Unit = {},
    val cancelPlan: () -> Unit = {},
    /** Overrides the safety reviewer for a blocked call (by call id). */
    val runAnyway: (String) -> Unit = {},
    val dismissReviewerBlock: (String) -> Unit = {},
    /** Compare models (docs/design/compare-models.md): the second model for the next send, or none. */
    val setCompare: (dev.locus.core.model.ModelRef?) -> Unit = {},
    /** "Keep this one" under an answer of a Compare turn: the message it answered and the model that wrote it. */
    val keepAnswer: (userMessageId: String, model: dev.locus.core.model.ModelRef) -> Unit = { _, _ -> },
    /** The comparison's estimate: send it, or not now. */
    val confirmCompare: () -> Unit = {},
    val dismissCompare: () -> Unit = {},
    /** Plan mode's "Run with" (docs/design/plan-run.md): the model the waiting plan runs on, or null for the chat's own. */
    val setPlanRun: (dev.locus.core.model.ModelRef?) -> Unit = {},
    /** Running the plan on another model: approve it, or not now. */
    val confirmPlanRun: () -> Unit = {},
    val dismissPlanRun: () -> Unit = {},
)

/**
 * A turn's work in one card: tool calls in order, with the model's narration between them as quiet
 * notes. Longer runs collapse to a summary (one tile per kind of tool, and the latest note). Build and
 * test runs sit at the bottom, one row per kind of check however often it ran ([CheckGroupRow]), and
 * stay in view when the steps are folded; memory the turn read is one row among the steps.
 */
@Composable
private fun StepsGroup(steps: List<ChatItem>, activeTool: String?) {
    fun running(call: ChatItem.ToolCall) = activeTool == call.name && call.result == null
    // Every call, a verification's included: for the count, the tiles and memory reads.
    val allCalls = remember(steps) { steps.mapNotNull { (it as? ChatItem.ToolCall) ?: (it as? ChatItem.Verification)?.call } }
    val groups = remember(steps) { checkGroups(steps) }
    // What the step list shows: check runs are in their group's row instead.
    val shown = remember(steps) { steps.filter { checkRunOf(it) == null } }
    val calls = shown.filterIsInstance<ChatItem.ToolCall>()
    // Which memory topics these steps read, worked out from the calls as they are (docs/design/memory-search.md).
    val reads = remember(allCalls) { memoryReads(allCalls) }

    @Composable
    fun StepList(items: List<ChatItem>) {
        items.forEach { step ->
            when (step) {
                // A helper (sub-agent) is a nested row with its own live state and transcript.
                is ChatItem.ToolCall -> if (step.name == dev.locus.core.model.SubagentTools.SPAWN || step.name == dev.locus.core.model.SubagentTools.SEND) SubagentRow(step) else ToolCallRow(step, running = running(step))
                is ChatItem.Note -> if (step.rule != null) RuleNoteRow(step) else StepNote(step.shown(LocalResources.current))
                is ChatItem.Thought -> ThoughtRow(step, Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs))
                else -> Unit
            }
        }
        if (reads.isNotEmpty()) MemoryReadRow(reads)
    }

    // A step that only thought (its tool calls were the checklist) needs no card around it.
    if (groups.isEmpty() && calls.isEmpty() && reads.isEmpty() && shown.all { it is ChatItem.Thought }) {
        Column { shown.forEach { ThoughtRow(it as ChatItem.Thought) } }
        return
    }
    // Short runs are shown in full; a summary would hide as much as it saves.
    val failed = calls.count { it.result?.isError == true && it.result.decision != ApprovalDecision.USER_DENIED }
    val latestNote = shown.lastOrNull { it is ChatItem.Note } as ChatItem.Note?
    // The row in the chat describes the latest step, live while the run goes.
    val resources = LocalResources.current
    val activity = remember(steps, resources) {
        latestActivity(
            steps = steps,
            toolLabel = { name, args, done -> localizedToolLabel(resources, name, args, done) },
            noteText = { it.shown(resources).asNote() },
            thoughtText = { thoughtLabel(resources, it.durationMs) },
        )
    }
    var showSummary by rememberSaveable(steps.first().key) { mutableStateOf(false) }
    StepsCard(
        firstKey = steps.first().key,
        count = allCalls.size,
        accents = allCalls.map { accentFor(it.name) },
        collapsible = calls.size > 2,
        failed = failed,
        anyRunning = calls.any(::running),
        latestNote = latestNote?.shown(LocalResources.current),
        activity = activity,
        onSummary = { showSummary = true },
        list = { StepList(shown) },
        footer = if (groups.isEmpty()) null else { divided ->
            if (divided || shown.isNotEmpty() || reads.isNotEmpty()) GroupDivider(inset = Spacing.md)
            groups.forEach { CheckGroupRow(it, running = ::running) }
        },
    )
    if (showSummary) SummarySheet(steps, activeTool = activeTool, onDismiss = { showSummary = false })
}

/**
 * The card around a turn's work (docs/design/chat-steps.md): with more than two calls, a summary row
 * ("N steps", one tile per kind of tool, failures, a working mark) that opens the [list], and the latest
 * narration under it while closed. [footer] goes under the list (told whether the summary row is shown).
 * Locus's own steps and an external agent's tool calls both use it.
 */
@Composable
internal fun StepsCard(
    firstKey: String,
    count: Int,
    accents: List<Pair<dev.locus.core.designsystem.Accent, androidx.compose.ui.graphics.vector.ImageVector>>,
    collapsible: Boolean,
    failed: Int,
    anyRunning: Boolean,
    latestNote: String?,
    /** The latest step's description; with [onSummary] the row shows this instead of the step count. */
    activity: String? = null,
    /** When set, tapping the summary row opens the Summary sheet instead of expanding inline. */
    onSummary: (() -> Unit)? = null,
    list: @Composable () -> Unit,
    footer: (@Composable (divided: Boolean) -> Unit)? = null,
) {
    var expanded by rememberSaveable(firstKey) { mutableStateOf(false) }
    LocusCard(contentPadding = PaddingValues(0.dp)) {
        if (collapsible) {
            val label = pluralStringResource(R.plurals.chat_screen_steps, count, count)
            val hideShowSteps = stringResource(
                when {
                    onSummary != null -> R.string.chat_summary_show
                    expanded -> R.string.chat_screen_hide_steps
                    else -> R.string.chat_screen_show_steps
                },
            )
            val failedText = if (failed > 0) pluralStringResource(R.plurals.chat_screen_n_failed, failed, failed) else ""
            val workingText = stringResource(R.string.chat_screen_working)
            val expandedText = stringResource(if (expanded) R.string.chat_changes_expanded else R.string.chat_changes_collapsed)
            // With a Summary sheet behind it, the row describes the latest step; the count and the
            // failures in full are in the sheet. A failure still shows here as its count.
            val describing = if (onSummary != null) activity else null
            Row(
                Modifier.fillMaxWidth().heightIn(min = Sizes.touchTarget)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = hideShowSteps) { if (onSummary != null) onSummary() else expanded = !expanded }
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                    .semantics {
                        contentDescription = (describing ?: label) +
                            (if (failed > 0) ", $failedText" else "") + (if (anyRunning) ", $workingText" else "")
                        stateDescription = expandedText
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (describing != null) {
                    Icon(
                        LocusIcons.Clock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(IconSize.small),
                    )
                    Text(
                        describing,
                        modifier = Modifier.padding(start = Spacing.sm).weight(1f),
                        style = LocusType.rowSupporting,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    // One tile per kind of tool used, so the summary shows what sort of work it was.
                    AccentTileStack(accents.distinctBy { it.first }.take(4))
                    Text(label, modifier = Modifier.padding(start = Spacing.sm).weight(1f), style = LocusType.rowSupporting)
                }
                if (anyRunning && (onSummary != null || !expanded)) WorkingMark(Modifier.padding(end = Spacing.sm), compact = true)
                if (failed > 0) Text(failedText, Modifier.padding(end = Spacing.sm), style = LocusType.chip, color = Locus.colors.critical)
                Icon(
                    LocusIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(IconSize.small).rotate(if (onSummary != null) 0f else if (expanded) 270f else 90f),
                )
            }
            // The latest narration under the row, unless the row itself already describes it.
            if (describing == null && (onSummary != null || !expanded) && latestNote != null) {
                SupportingText(latestNote.asNote(), Modifier.padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.sm), maxLines = 2)
            }
        }
        // One place for the list, open or folded, so its rows keep their state.
        AnimatedVisibility(!collapsible || (onSummary == null && expanded)) { Column { list() } }
        footer?.invoke(collapsible)
    }
}

/** The model's narration between steps: muted and compact, so it reads as a step, not a reply. */
@Composable
internal fun StepNote(text: String) {
    SupportingText(
        text.asNote(),
        Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm),
        style = LocusType.rowSupporting,
    )
}

/** Narration is shown as plain text: drop the emphasis and code markers it sometimes carries. */
private fun String.asNote(): String = trim().replace("**", "").replace("__", "").replace("`", "")

/** A new chat's suggestion: sent as the user's own message, in the app's language. */
private data class Suggestion(@param:androidx.annotation.StringRes val text: Int, val tool: String)

private val SUGGESTIONS = listOf(
    Suggestion(R.string.chat_screen_suggestion_web, "web_search"),
    Suggestion(R.string.chat_screen_suggestion_packing, "write_file"),
    Suggestion(R.string.chat_screen_suggestion_script, "run_command"),
    Suggestion(R.string.chat_screen_suggestion_week, "device_calendar_event"),
)

@Composable
private fun Suggestions(modifier: Modifier, onPick: (String) -> Unit, temporary: Boolean = false, onStarters: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(horizontal = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
    ) {
        Text(stringResource(if (temporary) R.string.chat_screen_temporary_title else R.string.chat_screen_welcome), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.entrance(0))
        SupportingText(
            stringResource(if (temporary) R.string.chat_screen_temporary_body else R.string.chat_screen_welcome_body),
            Modifier.padding(bottom = Spacing.md).entrance(1),
            style = LocusType.rowSupporting,
        )
        SUGGESTIONS.forEachIndexed { i, suggestion ->
            val text = stringResource(suggestion.text)
            LocusCard(Modifier.entrance(i + 2), onClick = { onPick(text) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (accent, icon) = accentFor(suggestion.tool)
                    AccentTile(accent, icon, size = IconSize.tileSmall)
                    Text(text, Modifier.padding(start = Spacing.md), style = LocusType.rowSupporting)
                }
            }
        }
        // More, by what the user does: starter prompts to add, then offered by `/` (docs/design/saved-prompts.md).
        onStarters?.let { open ->
            TextButton(onClick = open, modifier = Modifier.entrance(SUGGESTIONS.size + 2)) {
                Icon(LocusIcons.Sparkle, contentDescription = null, modifier = Modifier.padding(end = Spacing.xs).size(IconSize.small))
                Text(stringResource(dev.locus.core.ui.R.string.ui_prompt_starters))
            }
        }
    }
}

@Composable
internal fun UserBubble(
    text: String,
    attachments: List<Part.Attachment>,
    onEdit: () -> Unit,
    planMode: Boolean = false,
    /** Told to the agent while it worked: a lighter, smaller bubble with a label, inside the task rather than a new turn. */
    midTask: Boolean = false,
    branch: dev.locus.core.model.Branch? = null,
    branchEnabled: Boolean = true,
    onSwitch: (String) -> Unit = {},
    onFork: () -> Unit = {},
    /** Rewind here and Summarise from here ([HistoryMenuItems]); given a way to close the menu first. */
    historyMenu: @Composable (close: () -> Unit) -> Unit = {},
    /** In an imported archive: copy only (no edit or fork); the ‹ i/n › switcher stays. */
    archive: Boolean = false,
    /** The element the user picked in the browser and sent with it. */
    picked: String? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboard.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        SentAttachments(attachments)
        picked?.let { PickedElementChip(it) }
        if (planMode) Text(stringResource(R.string.chat_composer_plan_mode), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (midTask) Text(stringResource(R.string.chat_screen_mid_task), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (text.isNotBlank()) {
            Surface(
                color = if (midTask) MaterialTheme.colorScheme.primaryContainer.copy(alpha = Emphasis.muted) else MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = UserBubbleShape,
                modifier = Modifier.widthIn(max = Sizes.readable),
            ) {
                // Long-press for actions; history is append-only, so "edit" adds a branch beside this message.
                Box {
                    Text(
                        text,
                        Modifier.combinedClickable(onClick = {}, onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.chat_screen_message_actions))
                            .padding(horizontal = Spacing.lg, vertical = if (midTask) Spacing.sm else Spacing.md),
                        style = if (midTask) LocusType.rowSupporting else LocusType.rowTitle,
                    )
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_screen_copy)) },
                            leadingIcon = { Icon(LocusIcons.Copy, null) },
                            onClick = {
                                menu = false
                                scope.launch { clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText("Locus", text))) }
                            },
                        )
                        if (!archive) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.chat_screen_edit)) }, leadingIcon = { Icon(LocusIcons.Edit, null) }, enabled = branchEnabled, onClick = { menu = false; onEdit() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.chat_screen_fork)) }, leadingIcon = { Icon(LocusIcons.Branch, null) }, onClick = { menu = false; onFork() })
                            historyMenu { menu = false }
                        }
                    }
                }
            }
        }
        branch?.let { BranchSwitcher(it, enabled = branchEnabled, onSwitch = onSwitch) }
    }
}

/**
 * A message the user sent while the agent worked, waiting to join the chat: dimmed, with when it goes,
 * and Edit and Cancel until then.
 */
@Composable
private fun QueuedBubble(
    queued: dev.locus.core.data.agent.QueuedMessage,
    running: Boolean,
    editing: Boolean,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
        SentAttachments(queued.attachments)
        queued.result?.let(dev.locus.core.browser.PickedElement::shownIn)?.let { PickedElementChip(it) }
        if (queued.text.isNotBlank()) {
            Surface(
                // Not in the chat yet: dimmer than a sent message.
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = Emphasis.disabled),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = UserBubbleShape,
                border = androidx.compose.foundation.BorderStroke(
                    Stroke.regular,
                    MaterialTheme.colorScheme.primary.copy(alpha = if (editing) 0.8f else 0.25f),
                ),
                modifier = Modifier.widthIn(max = Sizes.readable),
            ) {
                Text(queued.text, Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md), style = LocusType.rowTitle)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The label wraps; the buttons keep their natural width.
            SupportingText(
                stringResource(if (running) R.string.chat_screen_queued_running else R.string.chat_screen_queued_idle),
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelSmall,
            )
            TextButton(onClick = onEdit) { Text(stringResource(R.string.chat_screen_edit)) }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.chat_screen_cancel)) }
        }
    }
}

/** ‹ 2/3 › under a message that has alternatives: which one is shown, and the neighbours to switch to. */
@Composable
private fun BranchSwitcher(branch: dev.locus.core.model.Branch, enabled: Boolean, onSwitch: (String) -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    val versionLabel = stringResource(R.string.chat_screen_version, branch.index + 1, branch.count)
    Row(verticalAlignment = Alignment.CenterVertically) {
        CompactIconButton(LocusIcons.ChevronLeft, stringResource(R.string.chat_screen_previous), onClick = { branch.previous?.let(onSwitch) }, enabled = enabled && branch.previous != null, tint = tint)
        Text(
            "${branch.index + 1}/${branch.count}",
            style = LocusType.mono,
            color = tint,
            modifier = Modifier.semantics { contentDescription = versionLabel },
        )
        CompactIconButton(LocusIcons.ChevronRight, stringResource(R.string.chat_screen_next), onClick = { branch.next?.let(onSwitch) }, enabled = enabled && branch.next != null, tint = tint)
    }
}

/** A turn that ended without reply text: its branch controls on their own. */
@Composable
private fun TurnEndRow(turn: TurnBranch, onRegenerate: (String) -> Unit, onSwitch: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Labelled: a lone arrow under nothing doesn't say what it does. Pulled back so its icon starts on the text's edge.
        TextButton(onClick = { onRegenerate(turn.from) }, modifier = Modifier.offset(x = -Spacing.md)) {
            Icon(LocusIcons.Regenerate, contentDescription = null, modifier = Modifier.size(IconSize.small))
            Text(stringResource(R.string.chat_screen_regenerate), Modifier.padding(start = Spacing.xs))
        }
        turn.branch?.let { BranchSwitcher(it, enabled = true, onSwitch = onSwitch) }
    }
}

/** A reply in another chat of this module (an external agent's): read only, with Copy and Read aloud. */
@Composable
internal fun ArchivedReplyText(text: String, reading: Boolean, onReadAloud: () -> Unit) =
    AssistantText(text, archive = true, reading = reading, onReadAloud = onReadAloud)

/**
 * A reply, with quiet actions under it: copy, regenerate, a menu (read aloud, fork, what was sent;
 * long-press on the reply itself selects text), and the ‹ i/n › switcher when the turn has alternatives.
 */
@Composable
private fun AssistantText(
    text: String,
    usage: TurnUsage? = null,
    /** The task this reply finished: its time and cost join the meta line, which opens it. */
    receipt: dev.locus.core.model.TaskReceipt? = null,
    receiptActions: ReceiptActions = ReceiptActions(),
    speed: dev.locus.core.ondevice.TurnSpeed? = null,
    /** A backup model wrote this reply: says which, under the reply. */
    fallbackNote: UiText? = null,
    turn: TurnBranch? = null,
    branchEnabled: Boolean = true,
    onRegenerate: (String) -> Unit = {},
    onSwitch: (String) -> Unit = {},
    onFork: () -> Unit = {},
    /** Rewind here and Summarise from here ([HistoryMenuItems]); given a way to close the menu first. */
    historyMenu: @Composable (close: () -> Unit) -> Unit = {},
    /** In an imported archive: no regenerate, fork or "what was sent" (it was never sent from here). */
    archive: Boolean = false,
    onWhatWasSent: () -> Unit = {},
    /** Read when the menu opens: false after a restart or for older replies, whose request isn't kept. */
    whatWasSentKept: () -> Boolean = { true },
    reading: Boolean = false,
    onReadAloud: () -> Unit = {},
    /** Save the task this reply ended as a workflow; null when that isn't offered. */
    onSaveWorkflow: (() -> Unit)? = null,
    /** The model that wrote this answer, where the turn has alternatives: a compact label above it. */
    model: dev.locus.core.model.ModelRef? = null,
    /** An answer of a Compare turn: "Keep this one", or "Kept" once picked (docs/design/compare-models.md). */
    compare: ComparePick? = null,
    onKeep: () -> Unit = {},
) {
    val clipboard = androidx.compose.ui.platform.LocalClipboard.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val copied = rememberCopyFeedback()
    var menu by remember { mutableStateOf(false) }
    var showReceipt by rememberSaveable { mutableStateOf(false) }
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    // Compact buttons, pulled left so the first icon lines up with the reply's text.
    val action = Modifier.offset(x = -Spacing.lg)
    // One quiet fact (the task's cost when known, else its time; an on-device reply's speed; the turn's
    // tokens), which opens the details: the run's receipt, or this reply's own figures.
    val resources = LocalResources.current
    val meta = replyFact(resources, usage, speed, receipt)
    val details = remember(usage, speed, resources) { replyDetails(resources, usage, speed) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    val opensDetails = receipt != null || details.isNotEmpty()
    val metaBelow = largeFont()
    val metaText: @Composable (String, Modifier) -> Unit = { line, modifier ->
        SupportingText(
            line,
            modifier.then(
                if (!opensDetails) Modifier
                else Modifier.clip(MaterialTheme.shapes.small)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = stringResource(R.string.chat_receipt_show_details)) {
                        if (receipt != null) showReceipt = true else showDetails = true
                    }
                    .heightIn(min = Sizes.touchTarget)
                    .wrapContentHeight(Alignment.CenterVertically)
                    .padding(horizontal = Spacing.xs),
            ),
            style = LocusType.mono,
            maxLines = 1,
        )
    }
    Column {
        if (model != null) AnswerModelLabel(model, readOnly = compare?.second == true)
        AssistantMarkdown(text)
        if (compare != null && !archive) KeepAnswerRow(compare, enabled = branchEnabled, onKeep = onKeep)
        fallbackNote?.let {
            SupportingText(it.asString(), Modifier.padding(top = Spacing.xs), style = LocusType.mono, maxLines = 2)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CompactIconButton(
                if (copied.shown) LocusIcons.Check else LocusIcons.Copy,
                stringResource(if (copied.shown) R.string.chat_screen_copied else R.string.chat_screen_copy_reply),
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText("Locus", text)))
                        copied.copied()
                    }
                },
                modifier = action,
                tint = tint,
            )
            if (turn != null && branchEnabled && !archive) {
                CompactIconButton(LocusIcons.Regenerate, stringResource(R.string.chat_screen_regenerate), onClick = { onRegenerate(turn.from) }, modifier = action, tint = tint)
            }
            Box {
                CompactIconButton(LocusIcons.More, stringResource(R.string.chat_screen_more_reply), onClick = { menu = true }, modifier = action, tint = tint)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (reading) R.string.chat_screen_stop_reading else R.string.chat_screen_read_aloud)) },
                        leadingIcon = { Icon(if (reading) LocusIcons.Stop else LocusIcons.Speaker, null) },
                        onClick = { menu = false; onReadAloud() },
                    )
                    if (!archive) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_screen_fork)) }, leadingIcon = { Icon(LocusIcons.Branch, null) }, onClick = { menu = false; onFork() })
                        historyMenu { menu = false }
                    }
                    onSaveWorkflow?.let { save ->
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_receipt_save_workflow)) }, leadingIcon = { Icon(LocusIcons.Play, null) }, onClick = { menu = false; save() })
                    }
                    if (receipt != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.chat_receipt_title)) }, leadingIcon = { Icon(LocusIcons.Gauge, null) }, onClick = { menu = false; showReceipt = true })
                    }
                    // Still opens when not kept: the sheet says why it can't be shown.
                    val kept = remember(menu) { menu && whatWasSentKept() }
                    if (!archive) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (kept) R.string.chat_sent_title else R.string.chat_screen_sent_not_kept)) },
                            leadingIcon = { Icon(LocusIcons.Code, null) },
                            onClick = { menu = false; onWhatWasSent() },
                        )
                    }
                }
            }
            turn?.branch?.let { BranchSwitcher(it, enabled = branchEnabled, onSwitch = onSwitch) }
            if (!metaBelow) meta?.let { metaText(it, Modifier.weight(1f, fill = false)) }
        }
        // At a large font the meta takes its own line rather than wrapping beside the buttons.
        if (metaBelow) meta?.let { metaText(it, Modifier) }
        // On its own line, so the usage line beside the actions keeps its room.
        if (reading) ReadingChip(onStop = onReadAloud)
    }
    if (showReceipt && receipt != null) {
        ReceiptSheet(receipt, receiptActions, onDismiss = { showReceipt = false }, reply = remember(speed, resources) { replyDetails(resources, null, speed) })
    }
    if (showDetails && receipt == null && details.isNotEmpty()) ReplyDetailsSheet(details, onDismiss = { showDetails = false })
}


/** One tool call: its kind's tile, what it did in plain words, and its state. Tap for the details. */
@Composable
private fun ToolCallRow(item: ChatItem.ToolCall, running: Boolean) {
    val decision = item.result?.decision
    val refused = decision == ApprovalDecision.USER_DENIED || decision == ApprovalDecision.POLICY_DENIED || decision == ApprovalDecision.REVIEWER_DENIED
    val failed = item.result?.isError == true && !refused
    val done = item.result != null && !failed && !refused
    val status = when {
        running -> ToolRowStatus.Running
        done -> ToolRowStatus.Done
        else -> ToolRowStatus.Said(
            stringResource(
                when {
                    item.result == null -> R.string.chat_screen_not_run
                    item.name == dev.locus.core.model.AgentControlTools.ASK_USER -> R.string.chat_screen_no_answer
                    decision == ApprovalDecision.USER_DENIED -> R.string.chat_screen_declined
                    decision == ApprovalDecision.POLICY_DENIED -> R.string.chat_screen_blocked
                    decision == ApprovalDecision.REVIEWER_DENIED -> R.string.chat_screen_reviewer_blocked
                    else -> R.string.chat_helper_failed
                },
            ),
            critical = failed,
        )
    }
    ToolStepRow(
        key = item.key,
        accent = accentFor(item.name),
        label = localizedToolLabel(item.name, item.argumentsJson, done = done),
        muted = refused,
        status = status,
        extras = { expanded ->
            if (item.name == dev.locus.core.model.AgentControlTools.ASK_USER && item.result != null) {
                val answer = if (item.result.isError) null else dev.locus.core.agent.tools.AskUser.shownAnswer(item.result.content)
                SupportingText(
                    answer?.let { stringResource(R.string.chat_screen_answered, it) } ?: stringResource(R.string.chat_screen_not_answered),
                    Modifier.padding(start = IconSize.large + Spacing.sm, top = Spacing.xxs),
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                )
            }
            // The images a tool showed the model (view_image), as it saw them.
            item.result?.images?.takeIf { it.isNotEmpty() }?.let { images ->
                ToolImages(images, Modifier.padding(start = IconSize.large + Spacing.sm, top = Spacing.xs))
            }
            // A browser step that ran: what the page looked like then (docs/design/browser.md, "The page as it was").
            if (done && item.name in dev.locus.core.browser.BrowserPages.SHOWS_PAGE) {
                item.result?.let { SeePageAction(it.callId, it, Modifier.padding(start = IconSize.large + Spacing.sm, top = Spacing.xs)) }
            }
        },
        details = {
            CodeBlock(stringResource(R.string.chat_screen_input), prettyJson(item.argumentsJson))
            // The safety envelope around outside text is for the model; the user sees the text itself.
            item.result?.let { CodeBlock(stringResource(R.string.chat_screen_result), dev.locus.core.model.Envelopes.strip(it.content).take(4000)) }
        },
    )
}

/** How a step row ends: a working mark, a done check, or a word ("Declined", "Failed"). */
internal sealed interface ToolRowStatus {
    data object Running : ToolRowStatus
    data object Done : ToolRowStatus
    data class Said(val text: String, val critical: Boolean) : ToolRowStatus
}

/**
 * A step row inside [StepsCard]: the kind's tile, what it did, and its [status]; [extras] show under it
 * always (told whether it's open), [details] when tapped open. Locus's tool calls and an external
 * agent's both use it.
 */
@Composable
internal fun ToolStepRow(
    key: String,
    accent: Pair<dev.locus.core.designsystem.Accent, androidx.compose.ui.graphics.vector.ImageVector>,
    label: String,
    muted: Boolean,
    status: ToolRowStatus,
    extras: @Composable androidx.compose.foundation.layout.ColumnScope.(expanded: Boolean) -> Unit = {},
    details: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)?,
) {
    var expanded by rememberSaveable(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().then(if (details != null) Modifier.clickable { expanded = !expanded } else Modifier).padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AccentTile(accent.first, accent.second, size = IconSize.large)
            Text(
                label,
                modifier = Modifier.padding(start = Spacing.sm).weight(1f),
                style = LocusType.rowSupporting,
                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when (status) {
                ToolRowStatus.Running -> WorkingMark(compact = true)
                ToolRowStatus.Done -> Icon(LocusIcons.Check, contentDescription = stringResource(R.string.chat_helper_done), modifier = Modifier.size(IconSize.small), tint = Locus.colors.live)
                is ToolRowStatus.Said -> Text(
                    status.text,
                    style = LocusType.chip,
                    color = if (status.critical) Locus.colors.critical else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        extras(expanded)
        if (details != null) {
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(top = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) { details() }
            }
        }
    }
}

@Composable
internal fun CodeBlock(label: String, code: String) {
    SupportingText(label, style = LocusType.chip)
    CodeSurface(Modifier.fillMaxWidth()) {
        SelectionContainer { Text(code, Modifier.padding(Spacing.sm), style = LocusType.code) }
    }
}

/** The turn in progress: streamed text so far, then one live line saying what it's doing. */
@Composable
private fun LiveTurn(state: ChatUiState, streamed: () -> String, reasoning: () -> String = { state.run.reasoning }) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        // Compare models: whose answer this is while the second model writes, and that it only reads.
        state.run.comparing?.let { ComparingLabel(it) }
        // Plan mode's "Run with": the approved plan runs on another model than the chat's.
        state.run.planRun?.let { PlanRunLabel(it) }
        val since = state.run.thinkingSince
        val thinking = since != null && state.run.thoughtMs == null
        if (since != null && state.run.running) LiveThinking(reasoning, since, state.run.thoughtMs)
        // Its own scope: only this reads the text, so a delta recomposes just the bubble.
        LiveText(streamed)
        val hasText by remember { derivedStateOf { streamed().isNotEmpty() } }
        liveStatus(state, thinking, hasText, LocalResources.current)?.let { (text, tone) ->
            // Live is Locus at work: the moving mark and the light across the line; anything else waits on the user.
            if (tone == Tone.Live) WorkingStatusLine(text.asString()) else StatusLine(text.asString(), tone)
        }
    }
}

/** The live line under the turn in progress, or null when there's nothing to add. */
internal fun liveStatus(state: ChatUiState, thinking: Boolean, hasText: Boolean, resources: Resources? = null): Pair<UiText, Tone>? = when {
    !state.run.running -> null
    // The budget card above the composer says it, with Stop and Continue.
    state.run.budgetPause != null -> null
    // The approval card above the composer says it, with the buttons.
    state.pendingApproval != null -> null
    state.pendingQuestion != null -> UiText.Res(R.string.chat_screen_waiting_answer) to Tone.Caution
    state.run.activeTool != null -> liveActivity(state.run.activeTool.orEmpty()) to Tone.Live
    // The agent's own progress line (core/agent text), in the user's language when the runner gave it as data.
    state.run.progress.isNotBlank() -> UiText.Plain((resources?.let { runProgress(it, state.run) } ?: state.run.progress).trim().lines().last()) to Tone.Live
    // The thinking block already says it's thinking.
    thinking -> null
    !hasText -> UiText.Res(R.string.chat_screen_thinking) to Tone.Live
    else -> null
}

@Composable
private fun LiveText(streamed: () -> String) {
    val text = streamed()
    if (text.isNotEmpty()) StreamingAssistantMarkdown(text)
}


/**
 * What the error banner offers for a model failure ([dev.locus.core.agent.RunFailure]): its Details sheet,
 * and the ways out a repeat suggests. A null action isn't offered (Summarise needs a chat long enough).
 */
internal class FailureActions(
    val onDetails: () -> Unit = {},
    val onCompact: (() -> Unit)? = null,
    val onSwitchModel: (() -> Unit)? = null,
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MessagesBanner(
    error: String?,
    notice: String?,
    onDismiss: () -> Unit,
    modifier: Modifier,
    onContinue: (() -> Unit)? = null,
    continueLabel: String = stringResource(R.string.chat_screen_continue),
    failure: dev.locus.core.agent.RunFailure? = null,
    failureActions: FailureActions = FailureActions(),
    errorNote: dev.locus.core.data.agent.RunNote? = null,
) {
    val shown = error ?: notice ?: return
    val model = failure?.takeIf { error != null }
    val resources = LocalResources.current
    // The advice (a repeat, a usage limit) goes under the error itself.
    // The request id is in Details, not the sentence; a dropped connection is said in words.
    val text = listOfNotNull(
        if (error != null) runErrorInWords(resources, shown, failure, errorNote) else shown,
        model?.let { failureAdviceInWords(resources, it) },
    ).joinToString("\n\n")
    Banner(text, if (error != null) Tone.Critical else Tone.Neutral, modifier, actionsBelow = model != null || hasSettingsAction(error), onDismiss = onDismiss) {
        if (model == null) {
            SettingsActionFor(error) // "… Add it in Settings → Models." gets "Open Models"
            onContinue?.let { TextButton(onClick = it) { Text(continueLabel) } }
        } else {
            // Up to five actions: they wrap rather than run off a narrow phone.
            androidx.compose.foundation.layout.FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsActionFor(error)
                TextButton(onClick = failureActions.onDetails) { Text(stringResource(R.string.chat_screen_details)) }
                if (model.suggestCompact) failureActions.onCompact?.let { TextButton(onClick = it) { Text(stringResource(R.string.chat_screen_summarise_chat)) } }
                if (model.suggestSwitchModel) failureActions.onSwitchModel?.let { TextButton(onClick = it) { Text(stringResource(R.string.chat_screen_switch_model)) } }
                onContinue?.let { TextButton(onClick = it) { Text(continueLabel) } }
            }
        }
    }
}

/**
 * The one banner when a run stopped (an error, or Locus closed) with messages still queued: "Locus
 * stopped. 2 queued messages weren't sent." The [error] is the run's own (core/agent) text.
 */
internal fun stoppedWithQueuedText(resources: Resources, error: String?, queued: Int): String =
    resources.joinSentences(
        listOf(error ?: resources.getString(R.string.chat_screen_stopped), resources.getQuantityString(R.plurals.chat_screen_queued_not_sent, queued, queued)),
    )

private val prettyPrinter = Json { prettyPrint = true }

private fun prettyJson(json: String): String =
    runCatching { prettyPrinter.encodeToString(JsonObject.serializer(), Json.parseToJsonElement(json) as JsonObject) }.getOrDefault(json)

/** "38k / 200k" in the header while a task runs with a budget; tap for this task's use and limits. */
@Composable
private fun BudgetMeterChip(meter: dev.locus.core.agent.BudgetMeter, paused: Boolean, onClick: () -> Unit) {
    val resources = LocalResources.current
    val text = budgetChip(resources, meter) ?: return
    val spoken = budgetSpokenChip(resources, meter) ?: text
    val near = meter.tokenLimit?.let { meter.tokens >= it * 0.8 } == true
    LocusChip(
        text,
        tone = if (paused || near) Tone.Caution else Tone.Neutral,
        onClick = onClick,
        contentDescription = stringResource(R.string.chat_screen_budget_description, spoken),
    )
}

/** "Paused at the task budget": which limit, what's been used, with Stop and Continue under it. */
@Composable
private fun BudgetPauseCard(pause: dev.locus.core.data.agent.BudgetPause, meter: dev.locus.core.agent.BudgetMeter?, onAnswer: (Boolean) -> Unit, modifier: Modifier) {
    val haptics = dev.locus.core.designsystem.rememberLocusHaptics()
    Banner(budgetPauseText(LocalResources.current, pause.message, meter, pause.reached), Tone.Caution, modifier, title = stringResource(R.string.chat_screen_budget_paused), actionsBelow = true) {
        TextButton(onClick = { haptics.reject(); onAnswer(false) }) { Text(stringResource(R.string.chat_screen_stop)) }
        Button(onClick = { haptics.confirm(); onAnswer(true) }) { Text(stringResource(R.string.chat_screen_continue)) }
    }
}

/**
 * "Reached the 200k-token budget for this task. Used …. Continue allows one more of the same." The
 * runner's "Paused: " prefix is dropped, since the card's title already says it paused. The reached
 * limit and the use so far come from core/agent as data ([reached], [meter]), worded in the user's language;
 * a message without its data is shown as it came.
 */
internal fun budgetPauseText(resources: Resources, message: String, meter: dev.locus.core.agent.BudgetMeter?, reached: dev.locus.core.agent.BudgetReached? = null): String {
    val sentence = reached?.takeIf { it.english == message }?.let { budgetReachedSentence(resources, it) }
        ?: message.removePrefix("Paused: ").replaceFirstChar { it.uppercase() }
    val used = meter?.let { resources.getString(R.string.chat_screen_budget_used, budgetUsed(resources, it)) }
    return resources.joinSentences(listOfNotNull(sentence, used, resources.getString(R.string.chat_screen_budget_continue_note)))
}

/** Context use in the header: a ring and the count. Tap for the breakdown. */
@Composable
private fun ContextMeter(tokens: ChatTokens, onClick: () -> Unit) = ContextMeter(tokens.fraction, tokens.context.toLong(), onClick)

/** The top bar's context meter: how full the context window is ([fraction]), or the token [count] when the window isn't known. */
@Composable
internal fun ContextMeter(fraction: Float?, count: Long, onClick: () -> Unit) {
    Row(
        Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = stringResource(R.string.chat_tokens_title), onClick = onClick)
            .heightIn(min = Sizes.touchTarget).padding(horizontal = Spacing.sm, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContextRing(fraction, size = IconSize.small)
        Text(
            fraction?.let { "${(it * 100).toInt()}%" } ?: compactCount(count),
            Modifier.padding(start = Spacing.xs),
            style = LocusType.mono,
            color = fraction?.takeIf { it >= 0.8f }?.let { levelColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun TokensSheet(tokens: ChatTokens, provider: ChatProvider?, canCompact: Boolean, onCompact: () -> Unit, onShowSent: () -> Unit, onDismiss: () -> Unit) {
    LocusSheet(
        title = stringResource(R.string.chat_tokens_title),
        subtitle = provider?.let { "${it.name} · ${dev.locus.core.model.ModelNames.short(it.model)}" },
        onDismiss = onDismiss,
        action = stringResource(R.string.chat_tokens_summarise_now).takeIf { canCompact },
        onAction = onCompact,
    ) {
        val fraction = tokens.fraction
        SupportingText(stringResource(R.string.chat_tokens_in_context), style = LocusType.label)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(compactCount(tokens.context.toLong()), style = MaterialTheme.typography.headlineMedium)
            SupportingText(
                tokens.window?.let { stringResource(R.string.chat_tokens_of_window, compactCount(it.toLong())) } ?: stringResource(R.string.chat_tokens_unit),
                Modifier.padding(start = Spacing.xs, bottom = Spacing.xs),
                style = LocusType.rowSupporting,
            )
        }
        if (fraction != null) {
            Meter(fraction, size = MeterSize.Medium, contentDescription = stringResource(R.string.chat_tokens_used_description))
            SupportingText(
                when {
                    fraction >= 0.8f -> stringResource(R.string.chat_tokens_nearly_full)
                    else -> stringResource(R.string.chat_tokens_percent_used, (fraction * 100).toInt())
                },
            )
        } else {
            SettingsLink(
                SettingsDestination.Models,
                hint = stringResource(R.string.chat_tokens_unknown_window),
                beforeOpen = onDismiss,
            )
        }
        GroupDivider(inset = 0.dp)
        SupportingText(stringResource(R.string.chat_tokens_this_chat), style = LocusType.label)
        TokenStat(stringResource(R.string.chat_tokens_requests), tokens.requests.toLong())
        TokenStat(stringResource(R.string.chat_tokens_in), tokens.totalInput, tokens.totalCached.takeIf { it > 0 && tokens.totalInput > 0 }?.let { stringResource(R.string.chat_tokens_from_cache, it * 100 / tokens.totalInput) })
        TokenStat(stringResource(R.string.chat_tokens_out), tokens.totalOutput)
        if (tokens.totalCacheWritten > 0) TokenStat(stringResource(R.string.chat_tokens_written), tokens.totalCacheWritten)
        // Per request: a warm cache reads most of the prompt and writes only the newest messages.
        if (tokens.recentSteps.any { it.read > 0 || it.written > 0 }) {
            SupportingText(stringResource(R.string.chat_tokens_cache_latest), style = LocusType.label)
            tokens.recentSteps.forEach { s ->
                SupportingText(
                    stringResource(R.string.chat_tokens_step, s.number, compactCount(s.input.toLong()), compactCount(s.read.toLong()), compactCount(s.written.toLong())) +
                        if (s.written1h > 0) " (" + stringResource(R.string.chat_tokens_step_hour, compactCount(s.written1h.toLong())) + ")" else "",
                    style = LocusType.mono,
                )
            }
        }
        GroupDivider(inset = 0.dp)
        CardGroup {
            ListRow(
                title = stringResource(R.string.chat_sent_title),
                subtitle = stringResource(R.string.chat_tokens_sent_subtitle),
                onClick = onShowSent,
                leading = { IconTile(LocusIcons.Code) },
                trailing = { RowChevron() },
            )
        }
    }
}

@Composable
internal fun TokenStat(label: String, value: Long, note: String? = null) {
    // The note sits under the label, not between label and figure: beside them, at 200% font it
    // squeezed the label to a letter a line and ran into the figure.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
            Text(label, style = LocusType.rowTitle)
            if (note != null) SupportingText(note)
        }
        // One format for every count on the sheet: exact, with the app's language's separators.
        val locale = androidx.compose.ui.platform.LocalResources.current.configuration.locales[0]
        Text(java.text.NumberFormat.getIntegerInstance(locale).format(value), style = LocusType.rowTitle.copy(fontFamily = LocusType.mono.fontFamily))
    }
}

/** Tappable follow-ups after a reply; tapping one sends it. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FollowUps(ideas: List<String>, visible: Boolean, onPick: (String) -> Unit) {
    // The last ones shown stay while they slide out, so the row doesn't empty before it's gone.
    val last = remember { arrayOf(ideas) }
    if (ideas.isNotEmpty()) last[0] = ideas
    AnimatedVisibility(
        visible = visible && ideas.isNotEmpty(),
        enter = fadeIn(Motion.standard()) + expandVertically(Motion.standard()),
        exit = fadeOut(Motion.quick()) + shrinkVertically(Motion.quick()),
    ) {
        SuggestionRow(last[0], onPick = onPick)
    }
}

/** A compaction checkpoint: older messages above stay readable, but the model now works from this summary. */
@Composable
internal fun CheckpointCard(
    item: ChatItem.Checkpoint,
    /** Edit the summary: only while the model hasn't read it yet (it's the chat's last message); null otherwise. */
    onEdit: (() -> Unit)? = null,
) {
    var open by rememberSaveable(item.key) { mutableStateOf(false) }
    LocusCard(onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(LocusIcons.Note, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(IconSize.medium))
            Text(
                pluralStringResource(R.plurals.chat_screen_summarised, item.replaced, item.replaced),
                Modifier.weight(1f).padding(start = Spacing.sm),
                style = LocusType.cardTitle,
            )
            Text(stringResource(if (open) R.string.chat_screen_hide else R.string.chat_screen_show), style = LocusType.chip, color = MaterialTheme.colorScheme.primary)
        }
        SupportingText(
            listOfNotNull(
                stringResource(
                    when {
                        item.partial -> R.string.chat_screen_summary_note_partial
                        item.keptAfter -> R.string.chat_screen_summary_note_kept_after
                        else -> R.string.chat_screen_summary_note
                    },
                ),
                stringResource(R.string.chat_screen_summary_edited).takeIf { item.edited },
            ).joinToString(" "),
        )
        AnimatedVisibility(open) { Column(Modifier.padding(top = Spacing.sm)) { AssistantMarkdown(item.summary) } }
        if (onEdit != null) {
            TextButton(onClick = onEdit, modifier = Modifier.offset(x = -Spacing.md)) {
                Icon(LocusIcons.Edit, contentDescription = null, modifier = Modifier.size(IconSize.small))
                Text(stringResource(R.string.chat_screen_summary_edit), Modifier.padding(start = Spacing.xs))
            }
        }
    }
}

/** What a live panel beside the chat shows. */
internal enum class LivePanelKind { Terminal, Browser }

private fun String.isBrowserTool() = startsWith("browser_")

/** The streamed text kept on screen after the runner clears it, until the saved message arrives. */
private class HeldStream {
    var text: String = ""
    var signature: Any? = null
}

/** Which live panel toggles the composer shows. */
internal data class PanelToggles(val terminal: Boolean, val browser: Boolean)

/**
 * A panel toggle shows only when its panel has something to show: commands this chat ran (or one running
 * now), and a page actually open in the browser that this chat used (or browsing now). An open terminal
 * panel keeps its toggle so it can be closed.
 */
internal fun panelToggles(items: List<ChatItem>, activeTool: String?, browserHasPage: Boolean, open: LivePanelKind?): PanelToggles =
    panelToggles(transcriptIndex(items), activeTool, browserHasPage, open)

/** The same from a [TranscriptIndex]: no pass over the transcript when only the tool in use changes (#321). */
internal fun panelToggles(index: TranscriptIndex, activeTool: String?, browserHasPage: Boolean, open: LivePanelKind?): PanelToggles {
    val terminal = index.usedTerminal || activeTool in TERMINAL_TOOLS || open == LivePanelKind.Terminal
    val browser = (index.usedBrowser && browserHasPage) || activeTool?.isBrowserTool() == true
    return PanelToggles(terminal, browser)
}

/**
 * What the chat screen needs from the whole transcript, found in one pass each time it changes rather than by
 * each row (#321): [taskByReply] is the task a reply belongs to (the first receipt after it, by the reply's key);
 * [lastUserKey] the newest user message; [usedTerminal] and [usedBrowser] whether the chat ran a command or used
 * the browser. Pure.
 */
internal data class TranscriptIndex(
    val taskByReply: Map<String, String>,
    val lastUserKey: String?,
    val usedTerminal: Boolean,
    val usedBrowser: Boolean,
)

internal fun transcriptIndex(items: List<ChatItem>): TranscriptIndex {
    val tasks = HashMap<String, String>()
    var nextTask: String? = null
    var lastUser: String? = null
    var terminal = false
    var browser = false
    for (i in items.indices.reversed()) {
        when (val item = items[i]) {
            is ChatItem.Receipt -> nextTask = item.receipt.taskId
            is ChatItem.Assistant -> nextTask?.let { tasks[item.key] = it }
            is ChatItem.User -> if (lastUser == null) lastUser = item.key
            is ChatItem.ToolCall -> {
                if (item.name in TERMINAL_TOOLS) terminal = true
                if (item.name.isBrowserTool()) browser = true
            }
            is ChatItem.Verification -> terminal = true
            else -> Unit
        }
    }
    return TranscriptIndex(tasks, lastUser, terminal, browser)
}

/** Shown when the user has scrolled up and something new arrived below. */
@Composable
private fun JumpToLatest(onClick: () -> Unit) {
    // The send arrow, pointing down.
    FloatingIconButton(LocusIcons.Send, stringResource(R.string.chat_screen_jump), onClick = onClick, rotation = 180f)
}

/**
 * What the live line says while a tool runs; the checklist and plan tools aren't "working with files".
 * Any other tool is named by core/model ([dev.locus.core.model.toolActivity]), in the user's language.
 */
private fun liveActivity(tool: String): UiText = when (tool) {
    dev.locus.core.model.AgentControlTools.TODO_WRITE -> UiText.Res(R.string.chat_screen_live_checklist)
    dev.locus.core.model.AgentControlTools.PLAN_PROPOSE -> UiText.Res(R.string.chat_screen_live_plan)
    else -> toolActivityText(tool)
}

private val TERMINAL_TOOLS = setOf("run_command", "ssh_exec", "ssh_job_start", "ssh_job_status", "ssh_job_stop", "linux_service_start", "linux_service_stop", "linux_service_list", "linux_service_log", "git_inspect", "git_commit", dev.locus.core.model.GitTools.RESTORE_FILE)

/**
 * A live view next to the chat: the browser the agent drives, or a terminal log of every Linux and
 * SSH command in this chat with its output, newest at the bottom.
 */
@Composable
private fun LivePanel(
    kind: LivePanelKind,
    state: ChatUiState,
    onClose: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenTerminal: () -> Unit,
    browserView: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    LocusCard(modifier, contentPadding = PaddingValues(0.dp)) {
        // The edge toggles pick the view, so the header just names it: "Terminal", or the page and its address.
        Row(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (kind == LivePanelKind.Browser) LocusIcons.Globe else LocusIcons.Terminal,
                contentDescription = null,
                modifier = Modifier.size(IconSize.medium),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f).padding(horizontal = Spacing.sm)) {
                val url = state.browserUrl.substringAfter("://").removeSuffix("/")
                val browserName = stringResource(R.string.chat_screen_browser)
                val title = when {
                    kind == LivePanelKind.Terminal -> stringResource(R.string.chat_screen_terminal)
                    !state.browserHasPage -> browserName
                    else -> state.browserTitle.ifBlank { url.substringBefore('/').ifBlank { browserName } }
                }
                Text(title, style = LocusType.cardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (kind == LivePanelKind.Browser && state.browserHasPage && url.isNotEmpty()) {
                    SupportingText(url, style = LocusType.mono, maxLines = 1)
                }
            }
            if (kind == LivePanelKind.Browser) {
                TextButton(onClick = onOpenBrowser) { Text(stringResource(R.string.chat_screen_full_screen)) }
            } else {
                // The panel is a log of the agent's commands; this opens a shell for the user.
                TextButton(onClick = onOpenTerminal) { Text(stringResource(R.string.chat_screen_open_terminal)) }
            }
            IconButton(onClick = onClose) { Icon(LocusIcons.Close, contentDescription = stringResource(R.string.chat_screen_close_panel), modifier = Modifier.size(IconSize.medium)) }
        }
        GroupDivider(inset = 0.dp)
        when (kind) {
            LivePanelKind.Terminal -> TerminalLog(state, Modifier.fillMaxSize())
            LivePanelKind.Browser -> if (browserView != null && state.browserHasPage) {
                Box(Modifier.fillMaxSize().clipToBounds()) { browserView(Modifier.fillMaxSize()) }
            } else {
                SupportingText(stringResource(R.string.chat_screen_browser_empty), Modifier.padding(Spacing.lg), style = LocusType.rowSupporting)
            }
        }
    }
}

@Composable
private fun TerminalLog(state: ChatUiState, modifier: Modifier) {
    val runs = state.items.mapNotNull { if (it is ChatItem.Verification) it.call else it as? ChatItem.ToolCall }.filter { it.name in TERMINAL_TOOLS }
    val listState = rememberLazyListState()
    LaunchedEffect(runs.size, runs.lastOrNull()?.result != null) { if (runs.isNotEmpty()) listState.animateScrollToItem(runs.size - 1) }
    if (runs.isEmpty()) {
        SupportingText(
            stringResource(R.string.chat_screen_terminal_empty),
            modifier.padding(Spacing.lg),
            style = LocusType.rowSupporting,
        )
        return
    }
    val terminalBg = if (Locus.isDark) TerminalColors.backgroundDark else TerminalColors.background
    val prompt = TerminalColors.prompt
    val output = TerminalColors.output
    LazyColumn(modifier.background(terminalBg), state = listState, contentPadding = PaddingValues(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items(runs, key = { it.key }) { run ->
            val args = runCatching { Json.parseToJsonElement(run.argumentsJson) as JsonObject }.getOrNull()
            fun arg(k: String) = (args?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.content
            val where = arg("host")?.let { "$it" } ?: "locus"
            val command = when (run.name) {
                "ssh_job_status" -> "# status of job ${arg("id") ?: "(all)"}"
                "ssh_job_stop" -> "# stop job ${arg("id")}"
                "linux_service_list" -> "# services"
                "linux_service_stop" -> "# stop service ${arg("name")}"
                "linux_service_log" -> "# log of ${arg("name")}"
                "git_inspect" -> "git ${arg("action") ?: "status"}"
                "git_commit" -> "git commit -m \"${arg("message")?.lineSequence()?.firstOrNull().orEmpty()}\""
                dev.locus.core.model.GitTools.RESTORE_FILE -> "git restore --source=HEAD --staged --worktree -- ${arg("path").orEmpty()}"
                else -> arg("command") ?: run.name
            }
            Column {
                Text("$where \$ $command", style = CodeTextStyle, color = prompt)
                val result = run.result
                when {
                    result == null && state.run.activeTool == run.name -> Text(stringResource(R.string.chat_screen_running), style = LocusType.code, color = output.copy(alpha = Emphasis.muted))
                    result == null -> Text(stringResource(R.string.chat_screen_not_run_paren), style = LocusType.code, color = output.copy(alpha = Emphasis.muted))
                    else -> Text(
                        dev.locus.core.agent.UntrustedContent.forDisplay(result.content).take(6_000),
                        style = CodeTextStyle,
                        color = if (result.isError) TerminalColors.error else output,
                    )
                }
            }
        }
    }
}

/** Why an agent couldn't be picked here, as the chat's feedback, once. */
@Composable
private fun AgentNotice(viewModel: ChatViewModel, feedbackState: dev.locus.core.designsystem.LocusFeedbackState) {
    val notice = viewModel.agentNotice.collectAsStateWithLifecycle().value?.asString() ?: return
    LaunchedEffect(notice) {
        feedbackState.show(notice, Tone.Critical)
        viewModel.agentNoticeShown()
    }
}
