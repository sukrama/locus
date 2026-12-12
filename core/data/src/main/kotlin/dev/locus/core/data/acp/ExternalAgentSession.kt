package dev.locus.core.data.acp

import dev.locus.core.agent.ToolException
import dev.locus.core.linux.LinuxNotInstalledException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Starts an agent's program: in Locus's Linux, over SSH, or a fake in tests. */
fun interface ExternalLauncher {
    suspend fun launch(command: String, where: ExternalWhere, scope: CoroutineScope): AcpTransport
}

/** Where an external chat's transcript and session id are kept. */
interface ExternalChatStore {
    suspend fun saveTranscript(chatId: String, transcript: ExternalTranscript)
    suspend fun saveSession(chatId: String, sessionId: String?)
}

/**
 * The project's files, for an agent on the phone (fs/read_text_file, fs/write_text_file): confined to the
 * session's folder, and writes recorded as the turn's changes. Throws [AcpException] to refuse.
 */
interface ExternalFiles {
    suspend fun read(chatId: String, cwd: String, path: String, line: Int?, limit: Int?): String
    suspend fun write(chatId: String, cwd: String, path: String, content: String, turnKey: String, callId: String)

    /** A file that controls the agent or the project's tooling (hooks, agent settings, MCP config): Locus asks first. */
    fun asksFirst(cwd: String, path: String): Boolean
}

/**
 * One external-agent chat's connection: starts the agent, speaks ACP with it ([AcpClient]), and keeps the
 * chat's [state]. Its own coroutine scope ends with [dispose].
 *
 * - [send] while offline starts the agent and sends once it's ready; [reconnect] picks the session up
 *   again with session/load when the agent supports it, else starts a new one and says so.
 * - [stop] sends session/cancel, answers waiting permission requests "cancelled" (the spec requires it),
 *   and if the agent hasn't ended the turn within [stopGrace], stops its program.
 * - [close] stops the program (the chat was left with nothing running, or deleted).
 */
// One object owns the chat's connection, turn and permission state so each change happens under one lock and one
// state flow; splitting it would spread that state across classes that must stay in step.
@Suppress("TooManyFunctions")
class ExternalAgentSession(
    val chatId: String,
    val spec: ExternalAgentSpec,
    val where: ExternalWhere,
    initial: ExternalTranscript,
    private var sessionId: String?,
    private val launcher: ExternalLauncher,
    private val store: ExternalChatStore,
    private val files: ExternalFiles?,
    parent: CoroutineScope,
    /** Told when a turn starts (true) and ends (false): the foreground service holds the process meanwhile. */
    private val onBusy: (Boolean) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    /** How long initialize may take: an agent that doesn't answer it at all is broken, not busy. */
    private val handshakeTimeout: Duration = 30.seconds,
    /** How long session/new and session/load may take. A turn itself has no limit. */
    private val sessionTimeout: Duration = 45.seconds,
    /** How long an agent-handled `authenticate` may take: the agent may be waiting for the user in a browser. */
    private val authTimeout: Duration = 3.minutes,
    /**
     * Whether the agent's sign-in is in place where it runs ([ExternalAgentSpec.credentialCheck]): true,
     * false, or null when Locus can't tell. Asked before session/new on the phone, and after a timeout anywhere.
     */
    private val signedIn: suspend () -> Boolean? = { null },
    private val stopGrace: Duration = 10.seconds,
    private val persistDelayMs: Long = 1_500,
    /** Runs the agent's terminal commands (terminal/create), for an agent on the phone; null: terminals aren't offered. */
    private val terminalStarter: TerminalStarter? = null,
    /** Why the project's rules block a command (as Locus's own run_command), or null. */
    private val blockReason: suspend (String) -> String? = { null },
    /** Saves the files and pictures the agent sends inline; null: they show as missing (tests). */
    private val media: ExternalMediaSink? = null,
    /** What the agent says about its plan in passing (a Claude window after a turn, Kiro's credits per turn). */
    private val onQuota: (QuotaSignal) -> Unit = {},
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val _state = MutableStateFlow(ExternalChatState(transcript = initial))

    /** The agent's id for the session this chat is in; null before the first one opened. */
    val sessionIdNow: String? get() = sessionId
    val state: StateFlow<ExternalChatState> = _state.asStateFlow()

    private val lock = Mutex()
    private var client: AcpClient? = null

    /** The running client's terminals; a new set with each start. */
    @Volatile private var terminals: ExternalTerminals? = null
    private var connectJob: Job? = null
    private var turnJob: Job? = null
    private var persistJob: Job? = null
    private val waiting = LinkedHashMap<Long, CompletableDeferred<String?>>()
    private val permissionIds = AtomicLong(0)
    private val writes = AtomicLong(0)

    /**
     * session/load replays the history as updates: Locus already has it, so they're not shown twice. A session
     * opened from the agent's list has no transcript in Locus yet: its replay is the transcript ([history]).
     */
    @Volatile private var replaying = false
    @Volatile private var history = false

    /** Set while Locus itself ends the connection, so its end isn't reported as a problem. */
    @Volatile private var closing = false

    /** Starts the agent if it isn't running or starting. */
    fun connect() {
        if (client?.connection?.isOpen == true || connectJob?.isActive == true) return
        connectJob = scope.launch { start() }
    }

    /** Set by [reconnect] with `anyway`: the next start doesn't ask [signedIn] first (Locus's check may be wrong). */
    @Volatile private var skipCheck = false

    /**
     * Stops the running agent and starts it again, resuming the session when it can. A message waiting
     * for a sign-in ([ExternalChatState.queued]) is sent once the session is open. [anyway]: start
     * without checking the sign-in first, for when the user knows better than the check.
     */
    fun reconnect(anyway: Boolean = false) {
        scope.launch {
            shutdown()
            skipCheck = anyway
            connect()
        }
    }

    /**
     * Sends [text] as the next prompt; starts the agent first when it isn't running. [preface] goes to the
     * agent before it without showing in the transcript (Locus's note that the user undid some of its writes).
     */
    fun send(text: String, preface: String? = null) = send(text, emptyList(), emptyList(), preface)

    /**
     * Sends [text] with [blocks] (files as resource links or their text, pictures) after it; [attachments] is
     * how the user's bubble shows them. A message of pictures or files alone is sent too.
     */
    fun send(text: String, blocks: List<AcpPromptBlock>, attachments: List<ExternalAttachment>, preface: String? = null) {
        val prompt = text.trim()
        val busy = _state.value.working || _state.value.queued != null
        if ((prompt.isEmpty() && blocks.isEmpty()) || busy) return
        _state.update { it.copy(transcript = it.transcript.user(prompt, clock(), attachments), failed = null) }
        persistSoon()
        val wire = preface?.let { "$it\n\n$prompt" } ?: prompt
        if (_state.value.phase == ExternalPhase.Ready) {
            runPrompt(wire, blocks)
        } else {
            _state.update { it.copy(queued = wire, queuedBlocks = blocks) }
            connect()
        }
    }

    /** Stop: cancels the turn; stops the program if the agent doesn't end it in time. */
    fun stop() {
        val phase = _state.value.phase
        if (phase is ExternalPhase.Connecting || _state.value.queued != null) {
            _state.update { it.copy(queued = null, queuedBlocks = emptyList()) }
            scope.launch { shutdown() }
            return
        }
        if (phase !is ExternalPhase.Working || phase.stopping) return
        _state.update { it.copy(phase = phase.copy(stopping = true)) }
        cancelPermissions()
        scope.launch {
            val c = client ?: return@launch
            val id = sessionId ?: return@launch
            runCatching { c.cancel(id) }
            val ended = withTimeoutOrNull(stopGrace) { turnJob?.join() }
            if (ended == null && turnJob?.isActive == true) {
                // The agent didn't end the turn: stop its program.
                shutdown()
                _state.update { it.copy(transcript = it.transcript.settle().notice(ExternalItem.Notice.Kind.STOPPED)) }
                persistNow()
            }
        }
    }

    /** The user's answer to permission request [id]: one of the agent's option ids, or null to cancel it. */
    fun answer(id: Long, optionId: String?) {
        val deferred = synchronized(waiting) { waiting.remove(id) } ?: return
        _state.update { s -> s.copy(permissions = s.permissions.filter { it.id != id }) }
        deferred.complete(optionId)
    }

    fun setMode(modeId: String) {
        val c = client
        val id = sessionId
        val before = _state.value.modes
        if (c == null || id == null || before == null) return
        _state.update { it.copy(modes = before.with(modeId)) }
        scope.launch {
            // runCatching: whatever the agent answers short of success, the switcher goes back to the mode it was in.
            runCatching { c.setMode(id, modeId) }.exceptionOrNull()?.let { e ->
                if (e is CancellationException) throw e
                _state.update { it.copy(modes = before) }
            }
        }
    }

    /**
     * Sets the session's option [id] to [value] (a select's value id, or "true"/"false"). Shown at once; the
     * agent's answer then gives every option as it stands (a new model may have other effort levels), and a
     * refusal puts the option back.
     */
    fun setOption(id: String, value: String) {
        val c = client
        val session = sessionId
        val option = _state.value.options.firstOrNull { it.id == id }?.takeIf { it.current != value }
        if (c == null || session == null || option == null) return
        _state.update { s -> s.copy(options = s.options.map { if (it.id == id) it.with(value) else it }) }
        scope.launch {
            // runCatching: whatever the agent answers short of success, the option goes back to what it was.
            runCatching { c.setConfigOption(session, option, value) }
                .onSuccess { after -> if (after != null) _state.update { it.copy(options = after) } }
                .exceptionOrNull()?.let { e ->
                    if (e is CancellationException) throw e
                    _state.update { s -> s.copy(options = s.options.map { if (it.id == id) option else it }) }
                }
        }
    }

    /**
     * The agent's earlier sessions in this chat's folder (session/list), a page at a time; starts the agent
     * first when it isn't running. Throws when the agent can't list them or doesn't start.
     */
    suspend fun listSessions(cursor: String? = null): AcpSessionPage {
        val c = ready()
        if (_state.value.agent?.listSessions != true) throw AcpException(AcpException.METHOD_NOT_FOUND, "Method not found: session/list")
        return c.listSessions(where.cwd, cursor, sessionTimeout)
    }

    /** The running client once the session is open, starting the agent if it isn't; throws when it doesn't open. */
    private suspend fun ready(): AcpClient {
        connect()
        val phase = _state.first { it.phase is ExternalPhase.Ready || it.phase is ExternalPhase.Working || it.phase is ExternalPhase.SignIn || (it.phase as? ExternalPhase.Offline)?.problem != null }.phase
        return client?.takeIf { phase is ExternalPhase.Ready || phase is ExternalPhase.Working } ?: throw AcpException(AcpException.INTERNAL_ERROR, "The agent isn't running.")
    }

    /** Stops a command the agent runs in a terminal (the tool row's Stop); the agent sees it end. */
    fun killTerminal(id: String) {
        val t = terminals ?: return
        scope.launch { runCatching { t.kill(id) } }
    }

    /**
     * Signs in with an agent-handled method (the agent does the login itself), then starts the session.
     * Starts the agent first when it was stopped (a sign-in found by Locus's check or a timeout stops it).
     */
    fun authenticate(methodId: String) {
        if (connectJob?.isActive == true) return
        connectJob = scope.launch {
            lock.withLock {
                val c = client?.takeIf { it.connection.isOpen } ?: launchAndGreet() ?: return@withLock
                _state.update { it.copy(phase = ExternalPhase.Connecting(ExternalPhase.Connecting.Step.SIGN_IN)) }
                // runCatching: any failure to sign in or open the session is shown as the chat's problem.
                runCatching {
                    c.authenticate(methodId, authTimeout)
                    openSession(c, check = false)
                }.exceptionOrNull()?.let { e -> if (e is CancellationException) throw e else failed(e) }
            }
        }
    }

    /** Stops the agent's program; the chat stays as it is. */
    suspend fun close() {
        shutdown()
        persistNow()
    }

    /** [close], then ends everything this session runs. */
    suspend fun dispose() {
        close()
        scope.cancel()
    }

    private suspend fun start() = lock.withLock {
        val c = launchAndGreet() ?: return@withLock
        val check = !skipCheck
        skipCheck = false
        // runCatching: opening the session fails in many ways (timeout, the agent ending); all are reported, not thrown.
        runCatching { openSession(c, check) }.exceptionOrNull()?.let { e -> if (e is CancellationException) throw e else failed(e, c) }
    }

    /** Starts the agent's program and does the handshake; null (with the chat's problem shown) when either fails. */
    private suspend fun launchAndGreet(): AcpClient? {
        closing = false
        _state.update { it.copy(phase = ExternalPhase.Connecting(ExternalPhase.Connecting.Step.STARTING)) }
        // runCatching: a launch fails in many ways (Linux, SSH, the program); each becomes the chat's problem.
        val transport = runCatching { launcher.launch(spec.launchCommand(where), where, scope) }.getOrElse { e ->
            if (e is CancellationException) throw e
            offline(launchProblem(e, where))
            return null
        }
        val c = AcpClient(
            transport, scope, Host(),
            files = files != null && !spec.ownTools,
            terminalAuth = where is ExternalWhere.Phone,
            terminals = terminalStarter != null && !spec.ownTools,
        )
        client = c
        terminals = terminalStarter?.let { starter -> ExternalTerminals(scope, starter, where.cwd, blockReason, onChange = ::terminalChanged) }
        c.start()
        scope.launch {
            val end = c.connection.awaitEnd()
            if (client === c) ended(end, transport)
        }
        // runCatching: the handshake's failures (timeout, version, the agent ending) are all reported, not thrown.
        return runCatching {
            _state.update { it.copy(phase = ExternalPhase.Connecting(ExternalPhase.Connecting.Step.HANDSHAKE)) }
            val info = c.initialize(handshakeTimeout)
            _state.update { it.copy(agent = info) }
            c
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            failed(e, c)
            null
        }
    }

    /**
     * session/load when there is one to resume and the agent can, else session/new; then the queued prompt.
     * With [check] on the phone, Locus first looks for the agent's sign-in, so an agent that would wait
     * for one instead of answering (Codex) never leaves the chat hanging. A session/new that times out
     * while the agent isn't signed in is a sign-in too, not a broken agent.
     */
    private suspend fun openSession(c: AcpClient, check: Boolean) {
        _state.update { it.copy(phase = ExternalPhase.Connecting(ExternalPhase.Connecting.Step.SESSION)) }
        val info = _state.value.agent
        val previous = sessionId
        val start = if (check && where is ExternalWhere.Phone && signedIn() == false) {
            signIn(info, ExternalPhase.SignIn.Why.NO_CREDENTIAL, stop = true)
            null
        } else {
            previous?.takeIf { info?.loadSession == true || info?.resumeSession == true }?.let { resume(c, info, it) } ?: newSession(c, info, previous)
        } ?: return
        sessionId = start.sessionId
        store.saveSession(chatId, start.sessionId)
        _state.update { it.copy(phase = ExternalPhase.Ready, modes = start.modes, options = start.options) }
        persistNow()
        _state.value.queued?.let { q ->
            val blocks = _state.value.queuedBlocks
            _state.update { it.copy(queued = null, queuedBlocks = emptyList()) }
            runPrompt(q, blocks)
        }
    }

    /**
     * Picks [previous] up again; null when the agent couldn't (a new session follows). With a transcript,
     * session/resume when the agent has it (nothing replayed), else session/load with its replay left out.
     * Without one (a session picked from the agent's list), session/load, whose replay becomes the transcript.
     */
    private suspend fun resume(c: AcpClient, info: AcpAgentInfo?, previous: String): AcpSessionStart? {
        val empty = _state.value.transcript.items.isEmpty()
        val load = info?.loadSession == true && (empty || info.resumeSession != true)
        replaying = true
        history = empty && load
        return try {
            val opened = runCatching { if (load) c.loadSession(previous, where.cwd, sessionTimeout) else c.resumeSession(previous, where.cwd, sessionTimeout) }
            opened.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            opened.getOrNull()?.also {
                when {
                    !empty -> add(ExternalItem.Notice.Kind.RESUMED)
                    // A session picked from the agent's list that it can't replay: say its messages aren't shown.
                    !load -> add(ExternalItem.Notice.Kind.RESUMED_WITHOUT_HISTORY)
                    else -> _state.update { s -> s.copy(transcript = s.transcript.settle()) }
                }
            }
        } finally {
            replaying = false
            history = false
        }
    }

    /** session/new; null when the agent needs a sign-in first (shown), including one that timed out while not signed in. */
    private suspend fun newSession(c: AcpClient, info: AcpAgentInfo?, previous: String?): AcpSessionStart? = try {
        c.newSession(where.cwd, sessionTimeout).also { if (previous != null) add(ExternalItem.Notice.Kind.NEW_SESSION) }
    } catch (e: AcpException) {
        if (!wantsSignIn(e)) throw e
        signIn(info)
        null
    } catch (e: AcpTimeoutException) {
        if (signedIn() == true) throw e
        signIn(info, ExternalPhase.SignIn.Why.TIMED_OUT, stop = true, stderr = c.stderrTail())
        null
    }

    /**
     * Whether an error from the agent means "sign in": ACP's auth_required code, and either the agent's words
     * say so ([AcpException.mentionsSignIn]) or Locus's check finds no sign-in. A -32000 about something else
     * from an agent that is signed in (Kiro's "temporarily suspended") is the agent's error, not a sign-in.
     */
    private suspend fun wantsSignIn(e: AcpException): Boolean =
        e.code == AcpException.AUTH_REQUIRED && (e.mentionsSignIn || signedIn() == false)

    /** Sends the message the agent last answered with an error again ([ExternalChatState.failed]). */
    fun retry() {
        val failed = _state.value.failed ?: return
        if (_state.value.working || _state.value.queued != null) return
        _state.update { it.copy(failed = null) }
        if (_state.value.phase == ExternalPhase.Ready) {
            runPrompt(failed.prompt, failed.blocks)
        } else {
            _state.update { it.copy(queued = failed.prompt, queuedBlocks = failed.blocks) }
            connect()
        }
    }

    /** Closes the error banner ([ExternalChatState.failed]); the notice stays in the transcript. */
    fun dismissFailure() {
        _state.update { it.copy(failed = null) }
    }

    /**
     * Shows the sign-in. [stop]: the agent's program is stopped first (it was waiting for a sign-in rather
     * than answering, or Locus's check found none); signing in then starts it again. The queued message stays.
     */
    private suspend fun signIn(info: AcpAgentInfo?, why: ExternalPhase.SignIn.Why = ExternalPhase.SignIn.Why.AUTH_REQUIRED, stop: Boolean = false, stderr: String = "") {
        if (stop) shutdown()
        val methods = info?.authMethods.orEmpty()
        val terminal = if (where is ExternalWhere.Phone) {
            methods.firstOrNull { it.terminal }?.let { m -> (listOf(spec.command) + m.args.map(::shellWord)).joinToString(" ") } ?: spec.signIn
        } else {
            null
        }
        _state.update { it.copy(phase = ExternalPhase.SignIn(methods.filter { !it.terminal || where is ExternalWhere.Phone }, terminal, why, stderr)) }
    }

    private fun runPrompt(text: String, blocks: List<AcpPromptBlock> = emptyList()) {
        val c = client ?: return
        val id = sessionId ?: return
        _state.update { it.copy(phase = ExternalPhase.Working(clock())) }
        onBusy(true)
        turnJob = scope.launch {
            try {
                // Text first (every agent takes it), then files and pictures.
                val stop = c.prompt(id, listOfNotNull(text.takeIf { it.isNotEmpty() }?.let { AcpPromptBlock.Text(it) }) + blocks)
                val notice = noticeFor(stop)
                _state.update { s -> s.copy(transcript = s.transcript.settle().let { t -> notice?.let { t.notice(it, stop.wire) } ?: t }) }
                if (client === c) _state.update { it.copy(phase = ExternalPhase.Ready) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: AcpClosedException) {
                // The connection's end is reported by its watcher.
            } catch (e: AcpException) {
                if (wantsSignIn(e)) {
                    // The message goes again once the user has signed in.
                    _state.update { it.copy(transcript = it.transcript.settle(), queued = text, queuedBlocks = blocks) }
                    signIn(_state.value.agent)
                } else {
                    // The agent's own words, with Retry (a suspended account, a quota): no sign-in would help.
                    val words = ExternalFailure.readable(e.message.orEmpty())
                    val failure = ExternalFailure(words, text, blocks)
                    _state.update { s -> s.copy(transcript = s.transcript.settle().notice(ExternalItem.Notice.Kind.FAILED, words.ifBlank { null }), phase = ExternalPhase.Ready, failed = failure) }
                }
            } finally {
                onBusy(false)
                withContext(NonCancellable) { persistNow() }
            }
        }
    }

    private fun ended(end: AcpEnd?, transport: AcpTransport) {
        client = null
        cancelPermissions()
        scope.launch { closeTerminals() }
        if (closing || end == AcpEnd.Stopped) {
            _state.update { it.copy(phase = ExternalPhase.Offline(), transcript = it.transcript.settle()) }
        } else {
            val problem = problemOf(end, transport.stderrTail())
            _state.update { s ->
                s.copy(
                    phase = ExternalPhase.Offline(problem),
                    transcript = if (s.transcript.items.isEmpty()) s.transcript else s.transcript.settle().notice(ExternalItem.Notice.Kind.ENDED, endDetail(end)),
                    queued = null,
                )
            }
        }
        scope.launch { persistNow() }
    }

    private suspend fun failed(e: Throwable, c: AcpClient? = client) {
        val tail = c?.stderrTail().orEmpty()
        val problem = when (e) {
            is AcpTimeoutException -> ExternalProblem.Timeout(tail, e.method)
            is TimeoutCancellationException -> ExternalProblem.Timeout(tail)
            is AcpVersionException -> ExternalProblem.Version(e.version)
            is AcpClosedException -> problemOf(e.end, e.stderrTail)
            else -> ExternalProblem.Failed(e.message ?: e::class.simpleName.orEmpty(), tail)
        }
        shutdown()
        offline(problem)
    }

    private fun offline(problem: ExternalProblem) {
        _state.update { it.copy(phase = ExternalPhase.Offline(problem), queued = null) }
    }

    private suspend fun shutdown() {
        val self = currentCoroutineContext()[Job]
        connectJob?.takeIf { it != self }?.cancel()
        val c = client ?: return
        closing = true
        client = null
        cancelPermissions()
        turnJob?.cancel()
        withContext(NonCancellable) { closeTerminals() }
        withContext(NonCancellable) { runCatching { c.stop() } }
        _state.update { it.copy(phase = ExternalPhase.Offline(), transcript = it.transcript.settle()) }
    }

    private fun cancelPermissions() {
        val pending = synchronized(waiting) { waiting.values.toList().also { waiting.clear() } }
        _state.update { it.copy(permissions = emptyList()) }
        pending.forEach { it.complete(null) }
    }

    /** A terminal's output or end, live in the chat. */
    private fun terminalChanged(view: ExternalTerminalView) {
        // Once it has ended, its output is kept in the tool call too, so a restart still shows it.
        _state.update { s -> s.copy(terminals = s.terminals + (view.id to view), transcript = if (view.running) s.transcript else s.transcript.withTerminal(view)) }
        if (!view.running) persistSoon()
    }

    /** Stops every terminal command and keeps how each ended in its tool call. */
    private suspend fun closeTerminals() {
        val t = terminals ?: return
        terminals = null
        val ended = t.closeAll()
        if (ended.isEmpty()) return
        _state.update { s -> s.copy(transcript = ended.fold(s.transcript) { tr, v -> tr.withTerminal(v) }, terminals = s.terminals - ended.map { it.id }.toSet()) }
    }

    private fun add(kind: ExternalItem.Notice.Kind, detail: String? = null) {
        _state.update { it.copy(transcript = it.transcript.notice(kind, detail)) }
    }

    private fun persistSoon() {
        if (persistJob?.isActive == true) return
        persistJob = scope.launch {
            delay(persistDelayMs)
            persistNow()
        }
    }

    private suspend fun persistNow() {
        runCatching { store.saveTranscript(chatId, _state.value.transcript) }
    }

    /** Asks the user; returns the chosen option id, or null when cancelled. */
    private suspend fun ask(call: AcpToolCall, options: List<AcpPermissionOption>, fromLocus: Boolean): String? {
        val id = permissionIds.incrementAndGet()
        val deferred = CompletableDeferred<String?>()
        synchronized(waiting) { waiting[id] = deferred }
        _state.update { it.copy(permissions = it.permissions + ExternalPermission(id, call, options, fromLocus)) }
        return try {
            deferred.await()
        } finally {
            synchronized(waiting) { waiting.remove(id) }
            _state.update { s -> s.copy(permissions = s.permissions.filter { it.id != id }) }
        }
    }

    private inner class Host : AcpClientHost {
        override fun onUpdate(sessionId: String, update: AcpUpdate) {
            // A replayed session's old usage says nothing about the plan now.
            if (!replaying) {
                when (update) {
                    is AcpUpdate.Usage -> update.planLimit?.let { onQuota(QuotaSignal.Window(it)) }
                    is AcpUpdate.PlanLimit -> onQuota(QuotaSignal.Window(update.window))
                    else -> Unit
                }
            }
            applyUpdate(saved(update))
        }

        override fun onNotification(method: String, params: kotlinx.serialization.json.JsonObject) {
            if (method == KIRO_METADATA) QuotaParsers.kiroMetering(params)?.let { onQuota(QuotaSignal.Credits(it)) }
        }

        // The bytes of a file or picture go to a file first ([saved]); the transcript keeps its path.
        private fun applyUpdate(update: AcpUpdate) {
            _state.update { s ->
                when (update) {
                    is AcpUpdate.ModeChanged -> s.copy(modes = s.modes?.with(update.modeId))
                    is AcpUpdate.Commands -> s.copy(commands = update.commands)
                    is AcpUpdate.ConfigOptions -> s.copy(options = update.options)
                    // The replay of a session Locus has a transcript of is history it already shows.
                    else -> if (replaying && !history) s else s.copy(transcript = if (history) s.transcript.history(update) else s.transcript.apply(update))
                }
            }
            if (update is AcpUpdate.ToolCall || update is AcpUpdate.ToolCallUpdate || update is AcpUpdate.AgentFile) persistSoon()
        }

        private fun saved(update: AcpUpdate): AcpUpdate = when (update) {
            is AcpUpdate.AgentFile -> update.copy(file = save(update.file))
            is AcpUpdate.ToolCall -> if (update.call.content.any { it.inline }) update.copy(call = update.call.copy(content = update.call.content.map(::save))) else update
            is AcpUpdate.ToolCallUpdate -> if (update.patch.content.orEmpty().any { it.inline }) update.copy(patch = update.patch.copy(content = update.patch.content?.map(::save))) else update
            else -> update
        }

        private val AcpToolContent.inline get() = this is AcpToolContent.File && file.inline

        private fun save(content: AcpToolContent): AcpToolContent = if (content is AcpToolContent.File && content.file.inline) AcpToolContent.File(save(content.file)) else content

        private fun save(file: ExternalFile): ExternalFile = if (!file.inline) file else media?.save(chatId, file) ?: file.copy(data = null, text = null)

        override suspend fun requestPermission(request: AcpPermissionRequest): String? {
            // The card shows the call as it stands: what the agent already said about it, with this request's details.
            var shown: AcpToolCall? = null
            _state.update { s ->
                val t = s.transcript.upsertTool(request.toolCall.id) { old -> (old?.apply(request.toolCall) ?: request.toolCall.toCall()).also { shown = it } }
                s.copy(transcript = t)
            }
            return ask(shown ?: request.toolCall.toCall(), request.options, fromLocus = false)
        }

        override suspend fun readTextFile(sessionId: String, path: String, line: Int?, limit: Int?): String {
            val f = files ?: throw AcpException(AcpException.METHOD_NOT_FOUND, "Method not found: fs/read_text_file")
            return f.read(chatId, where.cwd, path, line, limit)
        }

        override suspend fun createTerminal(sessionId: String, request: AcpTerminalRequest): String = terminalsOrRefuse("terminal/create").create(request)

        override suspend fun terminalOutput(sessionId: String, terminalId: String): AcpTerminalOutput = terminalsOrRefuse("terminal/output").output(terminalId)

        override suspend fun waitForTerminalExit(sessionId: String, terminalId: String): AcpTerminalExit =
            terminalsOrRefuse("terminal/wait_for_exit").waitForExit(terminalId)

        override suspend fun killTerminal(sessionId: String, terminalId: String) = terminalsOrRefuse("terminal/kill").kill(terminalId)

        override suspend fun releaseTerminal(sessionId: String, terminalId: String) {
            val ended = terminalsOrRefuse("terminal/release").release(terminalId) ?: return
            _state.update { s -> s.copy(transcript = s.transcript.withTerminal(ended), terminals = s.terminals - terminalId) }
            persistSoon()
        }

        private fun terminalsOrRefuse(method: String) = terminals ?: throw AcpException(AcpException.METHOD_NOT_FOUND, "Method not found: $method")

        override suspend fun writeTextFile(sessionId: String, path: String, content: String) {
            val f = files ?: throw AcpException(AcpException.METHOD_NOT_FOUND, "Method not found: fs/write_text_file")
            if (f.asksFirst(where.cwd, path)) {
                val call = AcpToolCall("locus-write-${writes.incrementAndGet()}", path, AcpToolKind.EDIT, AcpToolStatus.PENDING, listOf(AcpToolContent.Diff(path, null, content)), listOf(AcpLocation(path)))
                val options = listOf(AcpPermissionOption(ALLOW, ALLOW, AcpOptionKind.ALLOW_ONCE), AcpPermissionOption(REJECT, REJECT, AcpOptionKind.REJECT_ONCE))
                if (ask(call, options, fromLocus = true) != ALLOW) throw AcpException(AcpException.INTERNAL_ERROR, "The user didn't allow writing $path.")
            }
            val turn = _state.value.transcript.turnKey ?: "agent"
            f.write(chatId, where.cwd, path, content, turn, "acp-write-${writes.incrementAndGet()}")
        }
    }

    companion object {
        /** Locus's own option ids, for the question it asks before a write to the agent's settings. */
        const val ALLOW = "locus-allow"
        const val REJECT = "locus-reject"

        /** Kiro's own notification with the turn's context use and the credits it cost (kiro.dev/docs/cli/acp). */
        const val KIRO_METADATA = "_kiro.dev/metadata"

        /** Exit status of a program the shell couldn't find. */
        private const val NOT_FOUND = 127

        /** 128 + SIGSYS (31): seccomp refused a system call ("Bad system call"). */
        private const val SIGSYS_EXIT = 159

        private fun noticeFor(stop: AcpStopReason): ExternalItem.Notice.Kind? = when (stop) {
            AcpStopReason.CANCELLED -> ExternalItem.Notice.Kind.STOPPED
            AcpStopReason.REFUSAL -> ExternalItem.Notice.Kind.REFUSED
            AcpStopReason.MAX_TOKENS, AcpStopReason.MAX_TURN_REQUESTS -> ExternalItem.Notice.Kind.LIMIT
            AcpStopReason.END_TURN -> null
        }

        /** Why the agent's program didn't start, for the user. */
        private fun launchProblem(e: Throwable, where: ExternalWhere): ExternalProblem = when {
            e is LinuxNotInstalledException -> ExternalProblem.LinuxMissing(e.unavailableReason)
            e is ToolException && where is ExternalWhere.Ssh -> ExternalProblem.SshFailed(e.message.orEmpty())
            e is ToolException -> ExternalProblem.Failed(e.message.orEmpty())
            else -> ExternalProblem.Failed(e.message ?: e::class.simpleName.orEmpty())
        }

        private fun shellWord(s: String) = "'" + s.replace("'", "'\\''") + "'"

        internal fun endDetail(end: AcpEnd?): String? = when (end) {
            is AcpEnd.Exited -> "exit ${end.code}"
            is AcpEnd.Signalled -> end.name
            is AcpEnd.Disconnected -> end.reason
            else -> null
        }

        /** What an agent's end means for the user. */
        fun problemOf(end: AcpEnd?, stderr: String): ExternalProblem = when {
            end is AcpEnd.Disconnected -> ExternalProblem.SshDropped
            stderr.contains("Bad system call", ignoreCase = true) || (end as? AcpEnd.Exited)?.code == SIGSYS_EXIT || (end as? AcpEnd.Signalled)?.name == "SYS" ->
                ExternalProblem.BadSystemCall(stderr)
            (end as? AcpEnd.Exited)?.code == NOT_FOUND || (stderr.contains(": not found") || stderr.contains("command not found")) && (end as? AcpEnd.Exited)?.code != 0 ->
                ExternalProblem.NotInstalled(null)
            end is AcpEnd.Exited -> ExternalProblem.Exited(end.code, stderr)
            end is AcpEnd.Signalled -> ExternalProblem.Failed("Stopped by signal ${end.name}", stderr)
            else -> ExternalProblem.Failed("The agent's connection ended.", stderr)
        }
    }
}
