package dev.locus.core.designsystem

import android.content.res.Resources
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------------------------
// Meaning
// ---------------------------------------------------------------------------------------------

/**
 * What a status colour says. Brand is the accent ("Locus / your choice"); Live is running or done
 * well; Caution needs the user; Critical went wrong; Info is worth knowing and needs nothing.
 */
enum class Tone { Neutral, Brand, Live, Caution, Critical, Info }

@Composable
fun Tone.color(): Color = when (this) {
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.Brand -> MaterialTheme.colorScheme.primary
    Tone.Live -> Locus.colors.live
    Tone.Caution -> Locus.colors.caution
    Tone.Critical -> Locus.colors.critical
    Tone.Info -> Locus.colors.info
}

/** The tone's soft tint, for a chip or a tinted row. Translucent, so it works on any surface. */
@Composable
fun Tone.container(): Color =
    color().copy(alpha = if (this == Tone.Neutral) Emphasis.neutralContainer else Emphasis.toneContainer)

/** Text and icons on [container]: at least 4.5:1 in both themes (see [StatusColors]). */
@Composable
fun Tone.onContainer(): Color = when (this) {
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.Brand -> MaterialTheme.colorScheme.primary
    Tone.Live -> Locus.colors.onLiveContainer
    Tone.Caution -> Locus.colors.onCautionContainer
    Tone.Critical -> Locus.colors.onCriticalContainer
    Tone.Info -> Locus.colors.onInfoContainer
}

/**
 * Fades and lifts content in the first time it appears, staggered by [order]. Only the first
 * screenful animates; anything further down appears as-is so scrolling never waits on motion.
 */
fun Modifier.entrance(order: Int): Modifier = composed {
    // Previews and screenshot renders show the settled screen, not the first frame of the fade.
    val still = androidx.compose.ui.platform.LocalInspectionMode.current
    val progress = remember { Animatable(if (order > 8 || still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) {
            delay(order * Motion.STAGGER_MS.toLong())
            progress.animateTo(1f, Motion.standard())
        }
    }
    val lift = with(LocalDensity.current) { 6.dp.toPx() }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * lift
        val scale = 0.985f + 0.015f * progress.value
        scaleX = scale
        scaleY = scale
    }
}

/** A slight press-in for custom tappable surfaces. */
fun Modifier.pressable(onClick: () -> Unit, enabled: Boolean = true): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, Motion.quick(), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), enabled = enabled, onClick = onClick)
}

// ---------------------------------------------------------------------------------------------
// Surfaces
// ---------------------------------------------------------------------------------------------

/**
 * The one card. Neutral fill and a hairline edge; [glow] adds a soft light in the top-left corner
 * in the colour of what the card is about (one per screen at most). [outline] marks selection or
 * a card that needs attention.
 */
@Composable
fun LocusCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    glow: Color? = null,
    outline: Color? = null,
    contentPadding: PaddingValues = CardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.card)
    val dark = Locus.isDark
    val glowAlpha = if (dark) 0.20f else 0.10f
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Locus.colors.card)
            .then(
                if (glow != null) Modifier.drawBehind {
                    drawRect(Brush.radialGradient(listOf(glow.copy(alpha = glowAlpha), Color.Transparent), center = Offset.Zero, radius = size.maxDimension * 0.9f))
                } else Modifier,
            )
            .border(if (outline != null) Stroke.regular else Stroke.hairline, outline ?: Locus.colors.hairline, shape)
            .then(if (onClick != null) Modifier.pressable(onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * A [LocusCard]'s inset: [Spacing.lg] at the sides, the same as a [ListRow]'s, so a card's text starts
 * where a [SectionLabel] above it and the rows of a [CardGroup] next to it do; [Spacing.md] top and bottom.
 */
val CardPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md)

/** A card holding a list of [ListRow]s separated by inset hairlines. */
@Composable
fun CardGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    LocusCard(modifier, contentPadding = PaddingValues(0.dp), content = content)
}

@Composable
fun GroupDivider(inset: Dp = Spacing.lg) {
    Box(Modifier.padding(start = inset).fillMaxWidth().height(Stroke.hairline).background(Locus.colors.hairline))
}

/**
 * The one list row: optional leading tile, a title, a secondary line, and a trailing slot for a
 * status, value or chevron. 56dp minimum so every list has the same rhythm.
 *
 * With [enabled] false the row can't be tapped, TalkBack says it's disabled, and its content fades
 * to [Emphasis.disabled].
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    subtitleMaxLines: Int = 1,
    meta: (@Composable () -> Unit)? = null,
    titleMaxLines: Int = 1,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) = ListRow(AnnotatedString(title), modifier, subtitle, onClick, leading, trailing, subtitleMaxLines, meta, titleMaxLines, enabled, onLongClick, onLongClickLabel)

/** [ListRow] with a styled title: a command in [InlineCode] ([codeSpans]). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListRow(
    title: AnnotatedString,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    subtitleMaxLines: Int = 1,
    meta: (@Composable () -> Unit)? = null,
    titleMaxLines: Int = 1,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.row)
            .then(
                when {
                    onLongClick != null -> Modifier.combinedClickable(
                        enabled = enabled,
                        onClick = { onClick?.invoke() },
                        onLongClick = onLongClick,
                        onLongClickLabel = onLongClickLabel,
                    )
                    onClick != null -> Modifier.clickable(enabled = enabled, onClick = onClick)
                    !enabled -> Modifier.semantics { disabled() }
                    else -> Modifier
                },
            )
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            .alpha(if (enabled) 1f else Emphasis.disabled),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Box(Modifier.width(Spacing.md))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(title, Modifier.rowTitle(), style = MaterialTheme.typography.bodyLarge, maxLines = rowTitleLines(titleMaxLines), overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = subtitleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            meta?.invoke()
        }
        if (trailing != null) {
            Box(Modifier.width(Spacing.sm))
            Row(
                Modifier.atMostShare(TRAILING_SHARE),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                content = trailing,
            )
        }
    }
}

/** A neutral square tile for an icon, used where colour would carry no meaning. [contentDescription] is read by TalkBack. */
@Composable
fun IconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentDescription: String? = null,
) {
    Box(
        modifier.size(size).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(size / 3.5f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size * 0.56f)) }
}

/**
 * How far a [SectionLabel] and a [SectionNote] start in from the column they're in. On a screen it's
 * [Spacing.lg], where a card's rows start their content, so label, note and rows line up. A [LocusSheet]
 * sets it to zero: there the title, the subtitle and every line of text share the sheet's own edge, and
 * cards hang from it.
 */
val LocalSectionInset = staticCompositionLocalOf { Spacing.lg }

/**
 * Section title above a card: sentence case, quiet, with an optional action on the right. Its text
 * starts [LocalSectionInset] in, so label and rows line up on a screen and label and title in a sheet.
 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val hasAction = action != null && onAction != null
    // The action is a full touch target (48dp tall); the row's own top and bottom gaps shrink to
    // make room, so the label lands within a couple of dp of where it sits without one.
    Row(
        modifier.fillMaxWidth().padding(
            start = LocalSectionInset.current,
            end = Spacing.sm,
            top = if (hasAction) Spacing.md else Spacing.xl,
            bottom = if (hasAction) Spacing.xxs else Spacing.sm,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Box(
                Modifier.clip(RoundedCornerShape(Radius.chip)).clickable(onClick = onAction)
                    .sizeIn(minWidth = Sizes.touchTarget, minHeight = Sizes.touchTarget).padding(horizontal = Spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** One line of help under a section label or a card, on the [SectionLabel]'s column ([LocalSectionInset]). */
@Composable
fun SectionNote(text: String, modifier: Modifier = Modifier) {
    val inset = LocalSectionInset.current
    Text(
        text,
        modifier.padding(start = inset, end = inset, bottom = Spacing.sm),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ---------------------------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------------------------

/**
 * A state dot. Only a live dot moves, and only while something is up (a service, a mode). Locus doing
 * something now is the [WorkingMark] or [WorkingStatusLine], not this dot.
 */
@Composable
fun StatusDot(tone: Tone, modifier: Modifier = Modifier, size: Dp = IconSize.dot) {
    val color = tone.color()
    if (tone == Tone.Live) {
        val t = rememberInfiniteTransition(label = "live")
        val halo by t.animateFloat(0f, 1f, infiniteRepeatable(tween(Motion.PULSE_MS, easing = Motion.Easing), RepeatMode.Restart), label = "halo")
        Box(modifier.size(size * 2), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(size * (1f + halo)).alpha(0.45f * (1f - halo)).background(color, CircleShape),
            )
            Box(Modifier.size(size).background(color, CircleShape))
        }
    } else {
        Box(modifier.size(size).background(color, CircleShape))
    }
}

/**
 * A short state label: "Needs review", "Connected", "Failed". The status variant of [LocusChip];
 * new code can call `LocusChip(text, tone = …)` directly.
 */
@Composable
fun StatusPill(text: String, tone: Tone, modifier: Modifier = Modifier, dot: Boolean = false) {
    LocusChip(text, modifier, tone = tone, dot = dot)
}

/** "What's happening right now" in one line: a dot and a sentence. */
@Composable
fun StatusLine(text: String, tone: Tone, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StatusDot(tone, size = 7.dp)
        Text(
            text,
            Modifier.padding(start = if (tone == Tone.Live) Spacing.xxs else Spacing.sm),
            style = MaterialTheme.typography.labelLarge,
            // Text in a tone takes its on-container shade, which reaches 4.5:1 on the background too.
            color = if (tone == Tone.Neutral) MaterialTheme.colorScheme.onSurfaceVariant else tone.onContainer(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A banner that needs the user: tinted edge and corner glow in the tone, actions on the right, or
 * under the text with [actionsBelow]. Its text is never cut short: a warning is read whole. Actions
 * move under text that is longer than two short lines, or at a large font, so the text keeps its width.
 * [onDismiss] adds a close button at the header's end.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Banner(
    text: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    title: String? = null,
    actionsBelow: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val color = tone.color()
    // Dismiss sits in the header, at the top end, never alone on a row under the actions.
    val dismiss = @Composable {
        if (onDismiss != null) {
            IconButton(onClick = onDismiss) { Icon(LocusIcons.Close, contentDescription = stringResource(R.string.common_dismiss), modifier = Modifier.size(IconSize.medium)) }
        }
    }
    val below = actionsBelow || (actions != null && (text.length > BANNER_SIDE_ACTION_CHARS || LocalDensity.current.fontScale > 1.3f))
    LocusCard(modifier, glow = color, outline = color.copy(alpha = Emphasis.toneOutline)) {
        val body = @Composable { textModifier: Modifier ->
            Column(textModifier, verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (below) {
            if (onDismiss != null) {
                Row(verticalAlignment = Alignment.Top) {
                    body(Modifier.weight(1f).padding(top = Spacing.xs))
                    dismiss()
                }
            } else {
                body(Modifier.fillMaxWidth())
            }
            if (actions != null) {
                // Wraps onto a second line rather than squeezing a label to a letter a line (200% font).
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) { actions() }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                body(Modifier.weight(1f))
                // Sized to the buttons' own (intrinsic) width, so actions that ask for the full width (a FlowRow with
                // fillMaxWidth) can't take the row before the text is measured: a backup banner's message was left one
                // letter wide. The text keeps everything else.
                if (actions != null) {
                    Row(
                        Modifier.padding(start = Spacing.sm).width(IntrinsicSize.Max),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
                dismiss()
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Controls
// ---------------------------------------------------------------------------------------------

/**
 * A pill segmented control with a sliding selection. Used for tabs and for three-way choices
 * like Allow / Ask / Deny, so every switcher in the app looks and moves the same.
 *
 * When a label doesn't fit its equal share of the width (a large font, a long label), the options
 * become a row of pills sized to their labels that scrolls sideways, so every label is read whole.
 */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    selectedTint: @Composable (Int) -> Color? = { null },
) {
    // Grows with the user's font size so labels never clip.
    val height = (if (compact) 32.dp else 40.dp) * LocalDensity.current.fontScale.coerceIn(1f, 2f)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = Emphasis.subtleFill)
    val style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val haptics = rememberLocusHaptics()
    // A tick only when the choice moves: tapping the selected option changes nothing.
    val select: (Int) -> Unit = { i -> haptics.takeIf { i != selected }?.tick(); onSelect(i) }
    BoxWithConstraints(modifier.height(height).clip(Radius.pill).background(track).padding(3.dp)) {
        val segment = maxWidth / options.size
        val segmentPx = with(LocalDensity.current) { (segment - Spacing.sm * 2).toPx() }
        val fits = remember(options, style, segmentPx) { options.all { measurer.measure(it, style, maxLines = 1).size.width <= segmentPx } }
        val labelColor: @Composable (Int) -> Color = { i ->
            if (i == selected) selectedTint(i) ?: MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        }
        if (fits) {
            val offset by animateDpAsState(segment * selected, Motion.spring(), label = "segment")
            Box(
                Modifier.offset { IntOffset(offset.roundToPx(), 0) }.width(segment).fillMaxHeight()
                    .background(Locus.colors.raised, Radius.pill)
                    .border(Stroke.hairline, Locus.colors.hairline, Radius.pill),
            )
            Row(Modifier.fillMaxSize()) {
                options.forEachIndexed { i, label ->
                    val isSelected = i == selected
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(Radius.pill)
                            .semantics { role = Role.Tab; this.selected = isSelected }
                            .clickable { select(i) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = style, color = labelColor(i), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            val scroll = rememberScrollState()
            Row(Modifier.fillMaxSize().horizontalScroll(scroll)) {
                options.forEachIndexed { i, label ->
                    val isSelected = i == selected
                    Box(
                        Modifier.fillMaxHeight().clip(Radius.pill)
                            .then(
                                if (isSelected) {
                                    Modifier.background(Locus.colors.raised, Radius.pill).border(Stroke.hairline, Locus.colors.hairline, Radius.pill)
                                } else {
                                    Modifier
                                },
                            )
                            .semantics { role = Role.Tab; this.selected = isSelected }
                            .clickable { select(i) }
                            .padding(horizontal = Spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = style, color = labelColor(i), maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/**
 * The standard top bar: back, a title, an optional [subtitle] (one muted line: a project, a count, a
 * URL) or a custom [status] line under it, and actions. The title is marked as a heading for TalkBack.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocusTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    status: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        modifier = modifier,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background, scrolledContainerColor = MaterialTheme.colorScheme.background),
        navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(LocusIcons.Back, contentDescription = stringResource(R.string.common_back)) } },
        title = {
            Column {
                Text(
                    title,
                    Modifier.semantics { heading() },
                    style = LocusType.screenTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) SupportingText(subtitle, maxLines = 1)
                status?.invoke()
            }
        },
        actions = actions,
    )
}

// ---------------------------------------------------------------------------------------------
// Empty and loading
// ---------------------------------------------------------------------------------------------

/** Centered message for empty lists, with an optional icon above and action below. */
@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(Spacing.xxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) IconTile(icon, Modifier.padding(bottom = Spacing.lg).entrance(0), size = IconSize.hero)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.entrance(1))
        Text(
            body,
            modifier = Modifier.padding(top = Spacing.sm).widthIn(max = Sizes.readable).entrance(2),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) Column(Modifier.padding(top = Spacing.xl).entrance(3)) { action() }
    }
}

/**
 * For long lazy lists that should still look like one [CardGroup]: each row draws its own slice of
 * the card, rounded only at the group's first and last row.
 */
fun Modifier.cardSegment(index: Int, count: Int): Modifier = composed {
    val r = Radius.card
    val shape = RoundedCornerShape(
        topStart = if (index == 0) r else 0.dp,
        topEnd = if (index == 0) r else 0.dp,
        bottomStart = if (index == count - 1) r else 0.dp,
        bottomEnd = if (index == count - 1) r else 0.dp,
    )
    clip(shape).background(Locus.colors.card).border(Stroke.hairline, Locus.colors.hairline, shape)
}

// ---------------------------------------------------------------------------------------------
// Sheets
// ---------------------------------------------------------------------------------------------

/**
 * The one sheet, used instead of dialogs for forms, pickers and confirmations: a title, an
 * optional primary action in the header, and scrolling content that stays above the keyboard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocusSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: String? = null,
    actionEnabled: Boolean = true,
    actionTone: Tone = Tone.Brand,
    onAction: (() -> Unit)? = null,
    /** False when the content is its own lazy list (long content), which must not sit in a scrolling column. */
    scrollable: Boolean = true,
    /**
     * False while the sheet must stay open (work in progress with its own Cancel): Back, a swipe and a tap
     * outside then leave it where it is. Never hide a sheet without closing it: a hidden sheet's window
     * still covers the screen and takes every tap.
     */
    dismissible: Boolean = true,
    /**
     * True to open at half height and let a drag up expand to full, for a sheet read over what is
     * behind it rather than worked in. Only with [scrollable] false: the content is then its own
     * lazy list, whose nested scrolling expands the sheet before it scrolls itself. A scrolling
     * column keeps the no-drag rule above, so it cannot half-open.
     */
    partiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The sheet is a window of its own: a secret field in it ([SecretContent]) makes this window secure.
    val secrets = androidx.compose.runtime.remember { SecureWindow() }
    val canDismiss by androidx.compose.runtime.rememberUpdatedState(dismissible)
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = { if (canDismiss) onDismiss() },
        // A sheet whose content scrolls must not also drag: the two fight over the same gesture,
        // and on a full-height sheet the drag animation never settles — the whole sheet judders
        // up and down until it is closed. Back, a tap outside and its own buttons still close it.
        sheetGesturesEnabled = !scrollable,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(
            skipPartiallyExpanded = !(partiallyExpanded && !scrollable),
            confirmValueChange = { canDismiss || it != androidx.compose.material3.SheetValue.Hidden },
        ),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        modifier = modifier,
        properties = androidx.compose.material3.ModalBottomSheetProperties(
            securePolicy = if (secrets.secure) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit,
        ),
    ) {
        val sheetView = androidx.compose.ui.platform.LocalView.current
        val secure = secrets.secure
        androidx.compose.runtime.LaunchedEffect(secure) { markSensitive(sheetView, secure) }
        CompositionLocalProvider(LocalSecureWindow provides secrets) {
        Column(Modifier.fillMaxWidth().imePaddingCompat()) {
            // The action sits beside the title while the title keeps most of the width, and under it
            // otherwise (a long label, a large font), so the title is never squeezed to a column.
            SideOrBelow(
                Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.lg, bottom = Spacing.sm),
                gap = Spacing.sm,
                // A subtitle of more than two short lines keeps the full width: the action goes under it.
                // So does a large font (from 150%), where a short subtitle beside the action was squeezed to a word a line.
                mainShare = if (isLargeFont() || (subtitle?.length ?: 0) > SHEET_SUBTITLE_BESIDE_CHARS) 1f else 0.6f,
                main = {
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            ) {
                if (action != null && onAction != null) {
                    androidx.compose.material3.Button(
                        onClick = onAction,
                        enabled = actionEnabled,
                        colors = if (actionTone == Tone.Critical) {
                            androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Locus.colors.critical, contentColor = MaterialTheme.colorScheme.surface)
                        } else {
                            androidx.compose.material3.ButtonDefaults.buttonColors()
                        },
                    ) { Text(action) }
                }
            }
            CompositionLocalProvider(LocalSectionInset provides 0.dp) {
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).then(if (scrollable) Modifier.verticalScrollCompat() else Modifier)
                        .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.sm, bottom = if (scrollable) Spacing.xxl else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    content = content,
                )
            }
        }
        }
    }
}

private fun Modifier.imePaddingCompat() = this.then(Modifier.imePadding())

@Composable
private fun Modifier.verticalScrollCompat() = this.verticalScroll(androidx.compose.foundation.rememberScrollState())

// ---------------------------------------------------------------------------------------------
// Tokens
// ---------------------------------------------------------------------------------------------

/** 942 → "942", 12_400 → "12.4k", 1_000_000 → "1M", 1_087_500_000 → "1.1B", in the app's language. */
fun compactCount(resources: Resources, n: Long): String = when {
    n < 1_000 -> "$n"
    n < 100_000 -> resources.getString(R.string.designsystem_count_thousands, oneDecimal(n / 1_000.0))
    n < 1_000_000 -> resources.getString(R.string.designsystem_count_thousands, "${n / 1_000}")
    n < 100_000_000 -> resources.getString(R.string.designsystem_count_millions, oneDecimal(n / 1_000_000.0))
    n < 1_000_000_000 -> resources.getString(R.string.designsystem_count_millions, "${n / 1_000_000}")
    else -> resources.getString(R.string.designsystem_count_billions, oneDecimal(n / 1_000_000_000.0))
}

/**
 * [compactCount] in English ("12.4k"), for a line that is still put together in English. Screens use
 * [compactCount], which follows the app's language.
 */
fun compactCountEnglish(n: Long): String = when {
    n < 1_000 -> "$n"
    n < 100_000 -> "%.1fk".format(n / 1_000.0).replace(".0k", "k")
    n < 1_000_000 -> "${n / 1_000}k"
    n < 100_000_000 -> "%.1fM".format(n / 1_000_000.0).replace(".0M", "M")
    n < 1_000_000_000 -> "${n / 1_000_000}M"
    else -> "%.1fB".format(n / 1_000_000_000.0).replace(".0B", "B")
}

/** [compactCount] in the composition's resources. */
@Composable
@ReadOnlyComposable
fun compactCount(n: Long): String = compactCount(LocalResources.current, n)

/** 12.4 → "12.4", 12.0 → "12", in the default locale ("12,4" in Spanish). */
private fun oneDecimal(value: Double): String = "%.1f".format(value).let { s -> if (s.length > 2 && s[s.length - 1] == '0' && !s[s.length - 2].isDigit()) s.dropLast(2) else s }

/** Colour for how full something is: brand, then caution from 80%, critical from 95%. */
@Composable
fun levelColor(fraction: Float): Color = when {
    fraction >= 0.95f -> Locus.colors.critical
    fraction >= 0.80f -> Locus.colors.caution
    else -> MaterialTheme.colorScheme.primary
}

/** A small ring showing how much of the context window is used; an empty track when unknown. */
@Composable
fun ContextRing(fraction: Float?, modifier: Modifier = Modifier, size: Dp = 14.dp, color: Color? = null) {
    val track = Locus.colors.track
    // [color] for a ring that shows progress rather than a level (a checklist): its tone, not caution at 80%.
    @Suppress("NAME_SHADOWING") val color = color ?: fraction?.let { levelColor(it) } ?: track
    val sweep by animateFloatAsState((fraction ?: 0f) * 360f, Motion.slow(), label = "ring")
    androidx.compose.foundation.Canvas(modifier.size(size)) {
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = this.size.minDimension * 0.18f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val inset = stroke.width / 2
        val arcSize = androidx.compose.ui.geometry.Size(this.size.width - stroke.width, this.size.height - stroke.width)
        drawArc(track, 0f, 360f, false, topLeft = Offset(inset, inset), size = arcSize, style = stroke)
        if (sweep > 0f) drawArc(color, -90f, sweep, false, topLeft = Offset(inset, inset), size = arcSize, style = stroke)
    }
}

/**
 * A copy button's confirmation: [shown] for two seconds after [copied]. Android 13+ confirms
 * clipboard writes itself, so there it never shows and the button keeps its copy icon.
 */
@androidx.compose.runtime.Stable
class CopyFeedback internal constructor() {
    var shown by androidx.compose.runtime.mutableStateOf(false)
        internal set

    /** Call after writing to the clipboard. */
    fun copied() {
        if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.S_V2) shown = true
    }
}

@Composable
fun rememberCopyFeedback(): CopyFeedback {
    val feedback = remember { CopyFeedback() }
    if (feedback.shown) LaunchedEffect(Unit) { delay(2_000); feedback.shown = false }
    return feedback
}

/** A sheet subtitle longer than this (about two lines beside an action) puts the action under it. */
private const val SHEET_SUBTITLE_BESIDE_CHARS = 80

/** Banner text longer than this (about two lines at 360dp) puts its actions under it. */
private const val BANNER_SIDE_ACTION_CHARS = 90

/** The most of a row a trailing chip, value or button may take, so the title always keeps the rest. */
internal const val TRAILING_SHARE = 0.42f

/**
 * Measures this at no more than [share] of the width it's offered, so a trailing piece of a row can't
 * squeeze the title beside it to nothing at a large font. The piece wraps or ellipsizes inside instead.
 */
fun Modifier.atMostShare(share: Float): Modifier = layout { measurable, constraints ->
    val max = if (constraints.hasBoundedWidth) (constraints.maxWidth * share).toInt() else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = max.coerceAtLeast(constraints.minWidth.coerceAtMost(max))))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * [main] with [side] at its end, vertically centred, while [main] keeps at least [mainShare] of the
 * width; otherwise [side] goes under [main], at the start. For a title with an action, a message with a
 * button: at a large font or with a long label nothing is squeezed into a narrow column.
 */
@Composable
fun SideOrBelow(
    modifier: Modifier = Modifier,
    gap: Dp = Spacing.sm,
    mainShare: Float = 0.6f,
    main: @Composable () -> Unit,
    side: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(
        contents = listOf(main, side),
        modifier = modifier,
    ) { (mainMeasurables, sideMeasurables), constraints ->
        val width = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val sideWidth = sideMeasurables.maxOfOrNull { it.maxIntrinsicWidth(constraints.maxHeight) } ?: 0
        val beside = sideWidth == 0 || !constraints.hasBoundedWidth || width - sideWidth - gapPx >= width * mainShare
        if (beside) {
            val sides = sideMeasurables.map { it.measure(loose) }
            val sw = sides.maxOfOrNull { it.width } ?: 0
            val mainMax = if (sw == 0) width else (width - sw - gapPx).coerceAtLeast(0)
            val mains = mainMeasurables.map { it.measure(loose.copy(maxWidth = mainMax)) }
            val h = maxOf(mains.maxOfOrNull { it.height } ?: 0, sides.maxOfOrNull { it.height } ?: 0)
            layout(width, h) {
                mains.forEach { it.place(0, (h - it.height) / 2) }
                sides.forEach { it.place(width - it.width, (h - it.height) / 2) }
            }
        } else {
            val mains = mainMeasurables.map { it.measure(loose) }
            val sides = sideMeasurables.map { it.measure(loose) }
            val mh = mains.maxOfOrNull { it.height } ?: 0
            val sh = sides.maxOfOrNull { it.height } ?: 0
            layout(width, mh + gapPx + sh) {
                mains.forEach { it.place(0, 0) }
                sides.forEach { it.place(0, mh + gapPx) }
            }
        }
    }
}
