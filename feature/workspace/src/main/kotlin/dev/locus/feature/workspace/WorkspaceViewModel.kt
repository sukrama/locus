package dev.locus.feature.workspace

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.locus.core.agent.tools.TrashEntry
import dev.locus.core.agent.tools.Workspace
import dev.locus.core.designsystem.UiText
import dev.locus.core.linux.EngineTextError
import dev.locus.feature.workspace.linux.toUiText
import dev.locus.feature.workspace.preview.FileLoader
import dev.locus.feature.workspace.preview.OpenFile
import dev.locus.core.data.repository.WorkspaceEntry
import dev.locus.core.data.di.IoDispatcher
import dev.locus.core.data.repository.WorkspaceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WorkspaceUiState(
    val folder: String = ".",
    val entries: List<WorkspaceEntry> = emptyList(),
    val openFile: OpenFile? = null,
    val showTrash: Boolean = false,
    val trash: List<TrashEntry> = emptyList(),
    val message: UiText? = null,
    /** The trash entry the [message] can undo (a delete just made), offered as Undo on the snackbar. */
    val undoTrashId: String? = null,
    val loading: Boolean = true,
    /** A file opened from elsewhere (Home, a chat's sent file) that is still being read; the screen shows it loading. */
    val opening: String? = null,
    /** Workspace → Connected folders (docs/design/connected-folders.md), each with how it's doing (null while checking). */
    val connected: List<ConnectedFolderRow> = emptyList(),
    /** Projects a connected folder can be linked to. */
    val projects: List<dev.locus.core.model.Project> = emptyList(),
    /** A folder just picked, waiting for its name before it's connected. */
    val pendingConnect: PendingConnect? = null,
    /** The connected folder whose sheet is open. */
    val managing: String? = null,
    /** Why the open connected folder can't be listed (its grant was lost, it's gone); null when it can. */
    val folderError: UiText? = null,
    /**
     * A file or folder waiting for "Delete" to be confirmed, with the choice of Trash or permanent.
     * [PendingDelete.folder] is where a connected folder's file lives on the phone, null in the workspace.
     */
    val confirmingDelete: PendingDelete? = null,
) {
    /** The connected folder [folder] is in, or null for a workspace folder. */
    val connectedFolder: dev.locus.core.model.ConnectedFolder?
        get() = folder.split('/').takeIf { it.size >= 2 && it[0] == dev.locus.core.model.ConnectedFolders.PREFIX }
            ?.let { parts -> connected.firstOrNull { it.folder.name == parts[1] }?.folder }
}

/** A file or folder about to be deleted: its [path], its [name], and for a connected folder, where its [folder] is on the phone. */
data class PendingDelete(val path: String, val name: String, val folder: String?)

/** A connected folder and how it's doing; [status] is null until checked. */
data class ConnectedFolderRow(val folder: dev.locus.core.model.ConnectedFolder, val status: dev.locus.core.data.folders.FolderStatus? = null)

/** What the picker returned and the name being typed; [reconnectId] when it replaces a folder's lost grant. */
data class PendingConnect(val picked: dev.locus.core.data.folders.PickedFolder, val suggestedName: String)

@HiltViewModel
class WorkspaceViewModel @Inject constructor(
    private val repository: WorkspaceRepository,
    private val workspace: Workspace,
    /**
     * Where files are read. Injected rather than Dispatchers.IO so a test's reads run on its scheduler:
     * with the real IO pool, the load resumed on a worker thread under the test's unconfined Main and
     * raced the test thread (the "opening" state was already cleared before it was checked).
     */
    @param:IoDispatcher private val io: CoroutineDispatcher,
    /** At critical heat, running Linux services to suggest stopping; null in tests that don't need it. */
    private val linuxHeat: dev.locus.core.data.device.LinuxHeatAdvice? = null,
    /** Connected folders (docs/design/connected-folders.md); null in tests that don't need them. */
    private val folders: dev.locus.core.data.folders.ConnectedFolderRepository? = null,
    /** The projects a connected folder can be linked to; null in tests that don't need them. */
    private val projects: dev.locus.core.data.repository.ProjectRepository? = null,
) : ViewModel() {

    /** Services to suggest stopping while the phone is critically hot (never stopped without the user). */
    val heatServices: StateFlow<List<String>> = linuxHeat?.suggestion ?: MutableStateFlow(emptyList())

    fun stopServicesForHeat() = linuxHeat?.stopAll()

    fun dismissHeatServices() = linuxHeat?.dismiss()

    private val _uiState = MutableStateFlow(WorkspaceUiState())
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    init {
        refresh()
        folders?.let { repo ->
            viewModelScope.launch {
                repo.folders.collect { list ->
                    _uiState.update { s -> s.copy(connected = list.map { f -> ConnectedFolderRow(f, s.connected.firstOrNull { it.folder == f }?.status) }) }
                    checkFolders()
                }
            }
        }
        projects?.let { repo -> viewModelScope.launch { repo.all.collect { list -> _uiState.update { it.copy(projects = list) } } } }
    }

    /** Asks each connected folder's provider how it's doing (one query each). */
    private fun checkFolders() {
        val repo = folders ?: return
        viewModelScope.launch {
            val rows = _uiState.value.connected.map { row -> row.copy(status = runCatching { repo.status(row.folder) }.getOrNull()) }
            _uiState.update { s -> s.copy(connected = s.connected.map { r -> rows.firstOrNull { it.folder.id == r.folder.id } ?: r }) }
        }
    }

    /** The listing in flight. A newer refresh replaces it, so an older read can't land last and undo a newer one. */
    private var refreshing: Job? = null

    /**
     * Lists the folder and the trash. Each call cancels the one before it: two refreshes in a row (a delete
     * and then another) read on the IO pool and could finish in either order, and the older one's list
     * (one file still there, one fewer in Trash) would then overwrite the newer.
     */
    fun refresh(): Job {
        refreshing?.cancel()
        return launchSafely { list() }.also { refreshing = it }
    }

    private suspend fun list() {
        val folder = _uiState.value.folder
        val inConnected = repository.isConnected(folder)
        val entries = try {
            repository.list(folder)
        } catch (e: Exception) {
            if (e is CancellationException || !inConnected) throw e
            // A connected folder that can't be listed shows why in place of its files.
            _uiState.update { it.copy(entries = emptyList(), folderError = (e as? EngineTextError)?.text?.toUiText() ?: forUser(e.message), loading = false) }
            checkFolders()
            return
        }
        val trash = repository.trash()
        // Replaced while reading: the newer refresh writes.
        currentCoroutineContext().ensureActive()
        _uiState.update { it.copy(entries = entries, trash = trash, loading = false, folderError = null) }
    }

    /** Opens connected folder [folder] in the browser. */
    fun openConnected(folder: dev.locus.core.model.ConnectedFolder) {
        openedFromOutside = false
        _uiState.update { it.copy(folder = dev.locus.core.model.ConnectedFolders.pathOf(folder), loading = true, folderError = null, entries = emptyList()) }
        refresh()
    }

    /** The folder picker returned [uri]: name it before connecting, or, for [reconnectId], point that folder at it. */
    fun picked(uri: String, reconnectId: String? = null) = launchSafely {
        val repo = folders ?: return@launchSafely
        if (reconnectId != null) {
            repo.reconnect(reconnectId, uri)
            _uiState.update { it.copy(message = UiText.Res(R.string.workspace_files_reconnected)) }
            checkFolders()
            refresh()
            return@launchSafely
        }
        val picked = repo.describe(uri)
        val taken = _uiState.value.connected.map { it.folder.name }
        _uiState.update { it.copy(pendingConnect = PendingConnect(picked, dev.locus.core.model.ConnectedFolders.suggest(picked.displayName, taken))) }
    }

    fun cancelConnect() = _uiState.update { it.copy(pendingConnect = null) }

    /** Connects the picked folder as [name]. */
    fun connect(name: String, readOnly: Boolean) = launchSafely {
        val pending = _uiState.value.pendingConnect ?: return@launchSafely
        val folder = folders?.connect(pending.picked.uri, name.trim(), readOnly, pending.picked.source) ?: return@launchSafely
        _uiState.update { it.copy(pendingConnect = null, message = UiText.Res(R.string.workspace_files_connected_message, folder.name)) }
    }

    fun manage(id: String?) = _uiState.update { it.copy(managing = id) }

    /** Saves a connected folder's switches and project links. */
    fun saveFolder(folder: dev.locus.core.model.ConnectedFolder) = launchSafely { folders?.save(folder) }

    /** Disconnects [id]: Locus loses access; the files stay. */
    fun disconnect(id: String) = launchSafely {
        val name = _uiState.value.connected.firstOrNull { it.folder.id == id }?.folder?.name
        folders?.remove(id)
        val leaving = _uiState.value.connectedFolder?.id == id
        _uiState.update { it.copy(managing = null, message = UiText.Res(R.string.workspace_files_disconnected_message, name.orEmpty()), folder = if (leaving) "." else it.folder) }
        if (leaving) refresh()
    }

    fun open(entry: WorkspaceEntry) {
        // A file picked from the list closes back to the list, whatever opened the screen.
        openedFromOutside = false
        if (entry.isDirectory) {
            _uiState.update { it.copy(folder = entry.path) }
            refresh()
        } else if (repository.isConnected(entry.path)) {
            // A connected folder's file: the viewers read a copy; Open with… and Share use the provider's address.
            launchSafely {
                val (copy, uri) = repository.viewConnected(entry.path)
                _uiState.update { it.copy(openFile = FileLoader.load(entry.path, copy, io).copy(modified = entry.modified, contentUri = uri)) }
            }
        } else {
            launchSafely { _uiState.update { it.copy(openFile = FileLoader.load(entry.path, workspace.resolve(entry.path), io)) } }
        }
    }

    /** Set while a file opened from outside (Home's Recent files) is shown: closing it leaves the screen. */
    private var openedFromOutside = false

    /** Whether [openFromOutside] has run: it acts once per screen, not again after a rotation. */
    private var outsideHandled = false

    /**
     * Opens [path] (relative to the workspace) in the file viewer, as a tap on its row would, for a screen
     * opened on a file from elsewhere (Home's Recent files). Back then returns where it came from rather than
     * to the folder list. A file that has since been moved or deleted leaves the list showing, with a message.
     */
    fun openFromOutside(path: String) {
        if (outsideHandled) return
        outsideHandled = true
        _uiState.update { it.copy(opening = path) }
        launchSafely {
            try {
                val file = runCatching { workspace.resolve(path) }.getOrNull()
                if (file == null || !file.isFile) {
                    _uiState.update { it.copy(message = UiText.Res(R.string.workspace_files_gone, path.substringAfterLast('/'))) }
                    return@launchSafely
                }
                val loaded = FileLoader.load(path, file, io)
                openedFromOutside = true
                _uiState.update { it.copy(openFile = loaded) }
            } finally {
                _uiState.update { it.copy(opening = null) }
            }
        }
    }

    /** Returns false when already at the root (or closing a file opened from outside), so the screen can pop instead. */
    /**
     * Whether [up] stays in the Workspace. When it doesn't, the screen leaves its back to the app, so the
     * back gesture peeks at the screen underneath (predictive back) instead of being caught here.
     */
    fun canGoUp(state: WorkspaceUiState = _uiState.value): Boolean = when {
        state.openFile != null -> !openedFromOutside
        else -> state.showTrash || state.folder != "."
    }

    fun up(): Boolean {
        val state = _uiState.value
        when {
            state.openFile != null && openedFromOutside -> {
                openedFromOutside = false
                return false
            }
            state.openFile != null -> _uiState.update { it.copy(openFile = null) }
            state.showTrash -> _uiState.update { it.copy(showTrash = false) }
            state.folder != "." -> {
                // Up from a connected folder's top goes back to the workspace, where it's listed.
                val parent = state.folder.substringBeforeLast('/', ".").let { if (it == dev.locus.core.model.ConnectedFolders.PREFIX && state.connectedFolder != null) "." else it }
                _uiState.update { it.copy(folder = parent, folderError = null) }
                refresh()
            }
            else -> return false
        }
        return true
    }

    fun showTrash(show: Boolean) = _uiState.update { it.copy(showTrash = show) }

    fun import(uris: List<Uri>) = launchSafely {
        uris.forEach { repository.import(it, _uiState.value.folder) }
        _uiState.update { it.copy(message = UiText.Plural(R.plurals.workspace_files_imported, uris.size)) }
        refresh()
    }

    fun export(path: String, uri: Uri) = launchSafely {
        repository.export(path, uri)
        _uiState.update { it.copy(message = UiText.Res(R.string.workspace_files_exported, path.substringAfterLast('/'))) }
    }

    /**
     * Delete, from a row's menu or the viewer: always asks first, with Trash or permanent as the
     * choice. A connected folder's file also names where it lives, since deleting it removes it
     * from the person's own storage (and anything syncing it).
     */
    fun requestDelete(path: String) {
        val folder = if (repository.isConnected(path)) {
            _uiState.value.connected.firstOrNull { path.startsWith("${dev.locus.core.model.ConnectedFolders.PREFIX}/${it.folder.name}/") }
                ?.folder?.let { it.source.ifBlank { it.name } }
        } else {
            null
        }
        _uiState.update { it.copy(confirmingDelete = PendingDelete(path, path.substringAfterLast('/'), folder)) }
    }

    /** Deletes what [requestDelete] asked about: to Trash, or for good when [permanently]. */
    fun confirmDelete(permanently: Boolean) {
        val pending = _uiState.value.confirmingDelete ?: return
        _uiState.update { it.copy(confirmingDelete = null) }
        if (!permanently) {
            delete(pending.path)
            return
        }
        launchSafely {
            openedFromOutside = false
            repository.deletePermanently(pending.path)
            _uiState.update { it.copy(openFile = null, message = UiText.Res(R.string.workspace_files_deleted_permanently), undoTrashId = null) }
            refresh()
        }
    }

    fun cancelDelete() = _uiState.update { it.copy(confirmingDelete = null) }

    fun delete(path: String) = launchSafely {
        openedFromOutside = false
        val entry = repository.delete(path)
        val what = UiText.Res(if (entry.folderId != null) R.string.workspace_files_deleted_connected else R.string.workspace_files_moved_to_trash)
        _uiState.update { it.copy(openFile = null, message = what, undoTrashId = entry.id) }
        refresh()
    }

    /** Renames [path] within its folder; the list re-reads so the row lands in its new place. */
    fun rename(path: String, newName: String) = launchSafely {
        val renamed = repository.rename(path, newName)
        _uiState.update { it.copy(message = UiText.Res(R.string.workspace_files_renamed, renamed.substringAfterLast('/'))) }
        refresh()
    }

    /** The connected folder's own address for [path] (null in the workspace), handed to [onReady] for Share. */
    fun shareUri(path: String, onReady: (String?) -> Unit) = launchSafely {
        onReady(repository.shareUri(path))
    }

    fun restore(id: String) = launchSafely {
        val path = repository.restore(id)
        _uiState.update { it.copy(message = UiText.Res(R.string.workspace_files_restored, path), undoTrashId = null) }
        refresh()
    }

    fun purge(id: String) = launchSafely {
        repository.purge(id)
        refresh()
    }

    fun messageShown() = _uiState.update { it.copy(message = null, undoTrashId = null) }

    private fun launchSafely(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            // A refresh replaced by a newer one (or the screen closing): nothing went wrong.
            throw e
        } catch (e: Throwable) {
            // Anything else (a file too big to read included) shows as a message, as before.
            _uiState.update { it.copy(message = (e as? EngineTextError)?.text?.toUiText() ?: e.message?.let(UiText::Plain) ?: UiText.Res(dev.locus.core.designsystem.R.string.common_error_generic), loading = false) }
        }
    }
}

/**
 * The file layer's message (written for the agent, in English: it's core's) as the person reads it, beside a
 * Reconnect button: its advice for the agent becomes advice for the person, in the same language.
 */
internal fun forUser(message: String?): UiText =
    message?.let { UiText.Plain(it.replace("Ask the user to reconnect it in Workspace → Connected folders.", "Tap Reconnect and pick the folder again.")) }
        ?: UiText.Res(R.string.workspace_files_folder_unreadable)
