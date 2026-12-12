package dev.locus.feature.workspace

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.locus.core.data.repository.WorkspaceEntry
import dev.locus.core.designsystem.CompactIconButton
import dev.locus.core.designsystem.FileTypeIcon
import dev.locus.core.designsystem.IconSize
import dev.locus.core.designsystem.Locus
import dev.locus.core.designsystem.LocusIcons
import dev.locus.core.designsystem.Spacing

/**
 * The long-press menu for a file or folder row: a vertical card anchored to the row, opening below
 * it, or above it when there isn't room below (the row is near the bottom of the screen). It never
 * covers the row it belongs to. Tapping outside, scrolling, or Back dismisses it.
 */
@Composable
internal fun FileContextMenu(
    entry: WorkspaceEntry,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onCopyPath: () -> Unit,
    onShare: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val density = LocalDensity.current
    val provider = remember(density) {
        AnchoredMenuPosition(
            marginPx = with(density) { Spacing.lg.roundToPx() },
            gapPx = with(density) { Spacing.sm.roundToPx() },
        )
    }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(durationMillis = 140)) }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            Modifier
                .width(196.dp)
                .alpha(fade.value)
                .shadow(16.dp, shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
                .border(1.dp, Locus.colors.hairline, shape)
                .padding(vertical = Spacing.xs),
        ) {
            MenuItem(LocusIcons.Edit, stringResource(R.string.workspace_files_rename)) { onDismiss(); onRename() }
            MenuItem(LocusIcons.Copy, stringResource(R.string.workspace_files_copy_path)) { onDismiss(); onCopyPath() }
            if (onShare != null) {
                MenuItem(LocusIcons.Share, stringResource(R.string.workspace_files_share)) { onDismiss(); onShare() }
            }
            MenuItem(LocusIcons.Trash, stringResource(R.string.workspace_files_delete), tint = Locus.colors.critical) {
                onDismiss(); onDelete()
            }
        }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick).padding(horizontal = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(IconSize.small))
        Spacer(Modifier.width(Spacing.md))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}

/** Right-aligned to the anchor row; below it when that fits in the window, otherwise above it. */
internal class AnchoredMenuPosition(private val marginPx: Int, private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width - gapPx)
            .coerceIn(marginPx, (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx))
        val below = anchorBounds.bottom + gapPx
        val y = if (below + popupContentSize.height <= windowSize.height - marginPx) {
            below
        } else {
            anchorBounds.top - gapPx - popupContentSize.height
        }.coerceIn(marginPx, (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx))
        return IntOffset(x, y)
    }
}

/**
 * A file row turned into its own rename field: the name is edited in place, with the part before
 * the extension selected so typing replaces that and keeps the extension. Done (or the keyboard's
 * Done) saves through [onSave]; the close button abandons the edit.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RenameRow(
    entry: WorkspaceEntry,
    modifier: Modifier = Modifier,
    onSave: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var value by remember(entry.path) {
        val dot = entry.name.lastIndexOf('.')
        val selectTo = if (!entry.isDirectory && dot > 0) dot else entry.name.length
        mutableStateOf(TextFieldValue(entry.name, selection = androidx.compose.ui.text.TextRange(0, selectTo)))
    }
    val focus = remember { FocusRequester() }
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        // The keyboard is still rising; once it's up, scroll the row clear of it.
        delay(350)
        bringIntoView.bringIntoView()
    }
    Row(
        modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView).padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileTypeIcon(entry.name, entry.isDirectory)
        Spacer(Modifier.width(Spacing.md))
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            modifier = Modifier.weight(1f).focusRequester(focus),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSave(value.text) }),
        )
        CompactIconButton(
            LocusIcons.Check,
            stringResource(R.string.workspace_files_rename_save),
            onClick = { onSave(value.text) },
            tint = MaterialTheme.colorScheme.primary,
        )
        CompactIconButton(
            LocusIcons.Close,
            stringResource(R.string.workspace_files_rename_cancel),
            onClick = onCancel,
        )
    }
}

/**
 * "Delete report.pdf?" with the choice the person asked for: Trash by default (restorable, with
 * Undo), or the checkbox on for permanent. A connected folder's file says where it lives, since
 * deleting it removes it from the phone's own storage and anything syncing it.
 */
@Composable
internal fun DeleteConfirmSheet(pending: PendingDelete, onConfirm: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var permanently by remember(pending.path) { mutableStateOf(false) }
    dev.locus.core.designsystem.LocusSheet(
        title = stringResource(R.string.workspace_files_delete_title, pending.name),
        onDismiss = onDismiss,
    ) {
        dev.locus.core.designsystem.SupportingText(
            if (pending.folder != null) {
                stringResource(R.string.workspace_files_delete_connected_message, pending.folder)
            } else {
                stringResource(R.string.workspace_files_delete_message)
            },
        )
        Row(
            Modifier.fillMaxWidth().clickable { permanently = !permanently }.padding(vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Checkbox(checked = permanently, onCheckedChange = { permanently = it })
            Column {
                Text(
                    stringResource(R.string.workspace_files_delete_permanently),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (permanently) Locus.colors.critical else MaterialTheme.colorScheme.onSurface,
                )
                dev.locus.core.designsystem.SupportingText(stringResource(R.string.workspace_files_delete_permanently_note))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.workspace_files_cancel))
            }
            Spacer(Modifier.width(Spacing.sm))
            androidx.compose.material3.Button(
                onClick = { onConfirm(permanently) },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = Locus.colors.critical,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(R.string.workspace_files_delete))
            }
        }
    }
}
