package org.librehu.bridge.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.librehu.bridge.R

/*
 * The Material 3 Expressive pieces every screen uses, at the sizes of m3.material.io (Specs pages): buttons S (40 dp) and
 * M (56 dp, a screen's main action), icon buttons S / M / L, segmented lists, connected button groups, sliders S (track
 * 24 dp, handle 44 dp), search field 56 dp, loading indicator 48 dp. Touch areas: 48 dp, given by Material.
 */

/** Side margin of a page, space between its blocks. */
val PAGE = 16.dp

/** Widest a column of text and settings gets on a tablet or a phone turned sideways. */
val READING = 640.dp

private val SMALL = ButtonDefaults.MinHeight
val MEDIUM = ButtonDefaults.MediumContainerHeight

enum class Emphasis { FILLED, TONAL, OUTLINED, TEXT }

/** A button, its shape morphing on press; [height] S or [MEDIUM]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    emphasis: Emphasis = Emphasis.TONAL,
    height: androidx.compose.ui.unit.Dp = SMALL,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val shapes = ButtonDefaults.shapesFor(height)
    val padding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null)
    val m = modifier.heightIn(min = height)
    val content: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.padding(end = ButtonDefaults.iconSpacingFor(height)).size(ButtonDefaults.iconSizeFor(height)))
        }
        Text(text, style = ButtonDefaults.textStyleFor(height))
    }
    val c = MaterialTheme.colorScheme
    when (emphasis) {
        Emphasis.FILLED -> {
            val colors = if (danger) ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError) else ButtonDefaults.buttonColors()
            Button(onClick, shapes, m, enabled, colors, contentPadding = padding) { content() }
        }
        Emphasis.TONAL -> FilledTonalButton(onClick, shapes, m, enabled, contentPadding = padding) { content() }
        Emphasis.OUTLINED -> OutlinedButton(onClick, shapes, m, enabled, contentPadding = padding) { content() }
        Emphasis.TEXT -> {
            val colors = if (danger) ButtonDefaults.textButtonColors(contentColor = c.error) else ButtonDefaults.textButtonColors()
            TextButton(onClick, shapes, m, enabled, colors, contentPadding = padding) { content() }
        }
    }
}

enum class KeySize { SMALL, MEDIUM, LARGE }

/** An icon button, always with its [name] for screen readers. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IconKey(
    icon: ImageVector,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: KeySize = KeySize.SMALL,
    emphasis: Emphasis = Emphasis.TEXT,
    enabled: Boolean = true,
) {
    val (box, glyph, shapes) =
        when (size) {
            KeySize.SMALL -> Triple(IconButtonDefaults.smallContainerSize(), IconButtonDefaults.smallIconSize, IconButtonDefaults.shapes())
            KeySize.MEDIUM -> Triple(IconButtonDefaults.mediumContainerSize(), IconButtonDefaults.mediumIconSize, IconButtonDefaults.shapes(IconButtonDefaults.mediumRoundShape, IconButtonDefaults.mediumPressedShape))
            KeySize.LARGE -> Triple(IconButtonDefaults.largeContainerSize(), IconButtonDefaults.largeIconSize, IconButtonDefaults.shapes(IconButtonDefaults.largeRoundShape, IconButtonDefaults.largePressedShape))
        }
    val m = modifier.size(box)
    val content: @Composable () -> Unit = { Icon(icon, name, Modifier.size(glyph)) }
    when (emphasis) {
        Emphasis.FILLED -> FilledIconButton(onClick, shapes, m, enabled, content = content)
        Emphasis.TEXT -> IconButton(onClick, shapes, m, enabled, content = content)
        else -> FilledTonalIconButton(onClick, shapes, m, enabled, content = content)
    }
}

/** Title of a group of a page. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) = Text(
    text,
    style = MaterialTheme.typography.titleSmallEmphasized,
    color = MaterialTheme.colorScheme.primary,
    modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
)

// --- Lists ---------------------------------------------------------------------------------------------------------

/** Rows and cards: one tone above the page. The chosen or switched-on row keeps it, its control shows the state. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun lineColors(): ListItemColors {
    val c = MaterialTheme.colorScheme.surfaceContainer
    return ListItemDefaults.segmentedColors(containerColor = c, disabledContainerColor = c, selectedContainerColor = c)
}

/** A block of its own (gauge, chart), in the tone of the rows. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = Card(
    modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.largeIncreased,
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface),
) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), content = content)
}

/** One row of a segmented list ([index] of [count]: rounder corners at both ends), pressed or not. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Line(
    title: String,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    mono: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    val leading: (@Composable () -> Unit)? = icon?.let { { Icon(it, null, tint = if (enabled) iconTint else iconTint.copy(alpha = 0.38f)) } }
    val support: (@Composable () -> Unit)? =
        text?.takeIf { it.isNotEmpty() }?.let { { Text(it, fontFamily = if (mono) FontFamily.Monospace else null, maxLines = maxLines, overflow = TextOverflow.Ellipsis) } }
    val content: @Composable () -> Unit = { Text(title, maxLines = maxLines, overflow = TextOverflow.Ellipsis) }
    val m = modifier.fillMaxWidth()
    if (onClick == null) {
        SegmentedListItem(shapes, m.semantics(mergeDescendants = true) {}, leadingContent = leading, trailingContent = trailing, supportingContent = support, colors = lineColors(), content = content)
    } else {
        SegmentedListItem(onClick, shapes, m.semantics { role = Role.Button }, enabled, leading, trailing, supportingContent = support, colors = lineColors(), content = content)
    }
}

/** A row with a switch: the whole row turns it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwitchLine(
    title: String,
    checked: Boolean,
    index: Int,
    count: Int,
    text: String? = null,
    onChange: (Boolean) -> Unit,
) = SegmentedListItem(
    checked = checked,
    onCheckedChange = onChange,
    shapes = ListItemDefaults.segmentedShapes(index, count).run { copy(selectedShape = shape) }, // On is not "selected": same corners.
    modifier = Modifier.fillMaxWidth().semantics { role = Role.Switch },
    trailingContent = { Switch(checked, null) },
    supportingContent = text?.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
    colors = lineColors(),
) { Text(title) }

/** A row that holds a control (slider, choice, button) under its title. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ControlLine(
    index: Int,
    count: Int,
    title: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = SegmentedListItem(
    shapes = ListItemDefaults.segmentedShapes(index, count),
    modifier = Modifier.fillMaxWidth(),
    colors = lineColors(),
    supportingContent = if (title == null) null else ({ Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), content = content) }),
) {
    if (title == null) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), content = content)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f))
            trailing?.invoke()
        }
    }
}

/** Space between two rows of a segmented list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val LINE_GAP = ListItemDefaults.SegmentedGap

// --- States --------------------------------------------------------------------------------------------------------

enum class Tone { BUSY, INFO, WARNING, ERROR }

/** What is going on or went wrong, said by screen readers when it changes, with what to do about it in [actions]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatusCard(
    text: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    detail: String? = null,
    onClose: (() -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val (container, on) =
        when (tone) {
            Tone.ERROR -> c.errorContainer to c.onErrorContainer
            Tone.WARNING -> c.tertiaryContainer to c.onTertiaryContainer
            Tone.INFO -> c.secondaryContainer to c.onSecondaryContainer
            Tone.BUSY -> c.surfaceContainerHigh to c.onSurface
        }
    Card(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.largeIncreased, colors = CardDefaults.cardColors(container, on)) {
        Column(Modifier.padding(16.dp).animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when (tone) {
                    Tone.BUSY -> LoadingIndicator(Modifier.size(40.dp))
                    Tone.INFO -> Icon(Icons.Outlined.Info, null)
                    Tone.WARNING -> Icon(Icons.Outlined.WarningAmber, null)
                    Tone.ERROR -> Icon(Icons.Outlined.ErrorOutline, null)
                }
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(text, style = MaterialTheme.typography.bodyLarge)
                    if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium)
                }
                if (onClose != null) IconKey(Icons.Default.Close, stringResource(R.string.screen_close), onClose)
            }
            if (actions != null) {
                FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { actions() }
            }
        }
    }
}

/** A short wait: Material 3 Expressive's loading indicator, with what it waits for. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Waiting(text: String) =
    Column(
        Modifier.fillMaxWidth().padding(24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(8.dp),
        Alignment.CenterHorizontally,
    ) {
        LoadingIndicator()
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

/** Nothing to list: why, in a few words. */
@Composable
fun Nothing(
    text: String,
    action: (@Composable () -> Unit)? = null,
) = Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    action?.invoke()
}

/** A value shown, not touched: constellation, sensor. */
@Composable
fun Pill(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
) = Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = color) {
    Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
}

// --- Texts ---------------------------------------------------------------------------------------------------------

/** Longest explanation shown at once; the rest opens on demand. */
private const val LONG_TEXT = 120

private val SENTENCE_END = Regex("""[.!?।](?=\s)|[。！？]""")
private val CLAUSE_ENDS = listOf(Regex("""\s?[:;](?=\s)|[：；]"""), Regex("""\s?[(（]"""), Regex(""",(?=\s)|[，、]"""))

/**
 * The start of [text], [LONG_TEXT] characters at most, and whether there is more: cut after a sentence, else before a
 * colon, a bracket or a comma (punctuation of the 20 languages), else between two words.
 */
internal fun splitLong(text: String): Pair<String, Boolean> {
    if (text.length <= LONG_TEXT) return text to false
    SENTENCE_END.findAll(text).map { it.range.last + 1 }.lastOrNull { it in 20..LONG_TEXT }?.let { return text.substring(0, it) to true }
    for (clause in CLAUSE_ENDS) {
        clause.findAll(text).map { it.range.first }.lastOrNull { it in 40..LONG_TEXT }?.let { return text.substring(0, it).trim() + " …" to true }
    }
    val cut = text.lastIndexOf(' ', LONG_TEXT - 2).takeIf { it > 40 } ?: (LONG_TEXT - 2)
    return text.substring(0, cut).trim() + " …" to true
}

/** An explanation; a long one by its first sentence, the rest behind a button. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LongText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val (head, more) = remember(text) { splitLong(text) }
    var open by rememberSaveable(text) { mutableStateOf(false) }
    Column(modifier) {
        Text(if (open) text else head, style = style, color = color)
        if (more) {
            val h = ButtonDefaults.ExtraSmallContainerHeight
            TextButton(onClick = { open = !open }, shapes = ButtonDefaults.shapesFor(h), contentPadding = ButtonDefaults.contentPaddingFor(h)) {
                Text(stringResource(if (open) R.string.ui_less else R.string.ui_more), style = ButtonDefaults.textStyleFor(h))
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    null,
                    Modifier.padding(start = ButtonDefaults.iconSpacingFor(h)).size(ButtonDefaults.iconSizeFor(h)).graphicsLayer { rotationZ = if (open) 180f else 0f },
                )
            }
        }
    }
}

/** The search field of a list. */
@Suppress("DEPRECATION") // The one with a SearchBarState opens results of its own over the page.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchField(
    query: String,
    hint: String,
    modifier: Modifier = Modifier,
    onQuery: (String) -> Unit,
) = Surface(modifier.fillMaxWidth(), shape = SearchBarDefaults.inputFieldShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    SearchBarDefaults.InputField(
        query = query,
        onQueryChange = onQuery,
        onSearch = {},
        expanded = query.isNotBlank(),
        onExpandedChange = {},
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({ IconKey(Icons.Default.Close, stringResource(R.string.search_clear), { onQuery("") }) }),
        colors = SearchBarDefaults.inputFieldColors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
    )
}

// --- Choices and values --------------------------------------------------------------------------------------------

class Option(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
)

/**
 * One choice among several: a connected button group while they are four at most and hold on one line, a drop-down menu
 * otherwise.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Choice(
    options: List<Option>,
    selected: String?,
    name: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val style = ButtonDefaults.textStyleFor(SMALL)
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widths =
            remember(options, density, style) {
                options.map { o -> with(density) { measurer.measure(o.label, style, maxLines = 1).size.width.toDp() } + SIDES + if (o.icon != null) ICON else 0.dp }
            }
        val gaps = ButtonGroupDefaults.ConnectedSpaceBetween * (options.size - 1)
        // Each button takes a share of the width in proportion to its name: all fit as soon as their sum does.
        val total = widths.fold(0.dp) { a, w -> a + w }
        if (options.size in 1..4 && total + gaps <= maxWidth) {
            Row(Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = name }, Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                options.forEachIndexed { i, o ->
                    ToggleButton(
                        checked = o.id == selected,
                        onCheckedChange = { if (o.id != selected) onSelect(o.id) },
                        modifier = Modifier.weight(widths[i].value).semantics { role = Role.RadioButton },
                        shapes =
                            when {
                                options.size == 1 -> ToggleButtonDefaults.shapesFor(SMALL)
                                i == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                i == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                        colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentPadding = PaddingValues(horizontal = SIDES / 2, vertical = 8.dp),
                    ) {
                        if (o.icon != null) Icon(o.icon, null, Modifier.padding(end = 8.dp).size(ToggleButtonDefaults.IconSize))
                        Text(o.label, maxLines = 1)
                    }
                }
            }
        } else {
            Dropdown(options, selected, name, onSelect)
        }
    }
}

private val SIDES = 24.dp
private val ICON = 28.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Dropdown(
    options: List<Option>,
    selected: String?,
    name: String,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        TextField(
            value = options.firstOrNull { it.id == selected }?.label.orEmpty(),
            onValueChange = {},
            readOnly = true,
            maxLines = 2,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            colors = ExposedDropdownMenuDefaults.textFieldColors(),
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth().semantics { contentDescription = name },
        )
        ExposedDropdownMenu(open, { open = false }, shape = MenuDefaults.standaloneGroupShape, containerColor = MenuDefaults.groupStandardContainerColor) {
            options.forEachIndexed { i, o ->
                SelectableDropdownMenuItem(
                    selected = o.id == selected,
                    onClick = {
                        open = false
                        if (o.id != selected) onSelect(o.id)
                    },
                    text = { Text(o.label) },
                    shapes = MenuDefaults.itemShape(i, options.size),
                    leadingIcon = o.icon?.let { { Icon(it, null) } },
                    selectedLeadingIcon = { Icon(Icons.Default.Check, null) },
                )
            }
        }
    }
}

/**
 * A slider of whole numbers, size S. [name] and [shown] (the value with its unit) are what a screen reader says; it moves
 * by [Scale], and tells the values themselves, not the positions.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ValueSlider(
    value: Int,
    scale: Scale,
    name: String,
    shown: String,
    modifier: Modifier = Modifier,
    onChange: (Int) -> Unit,
    onDone: (Int) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val position = scale.position(value)
    val state = remember(scale) { SliderState(position, scale.stops) }
    SideEffect { if (state.value != position) state.value = position }
    Slider(
        state = state,
        onValueChange = { onChange(scale.value(it)) },
        onValueChangeFinished = { onDone(value) },
        interactionSource = interaction,
        modifier =
            modifier.semantics {
                contentDescription = name
                stateDescription = shown
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), scale.min.toFloat()..scale.max.toFloat())
                setProgress { target ->
                    val v = scale.nearest(target.toDouble())
                    onChange(v)
                    onDone(v)
                    true
                }
            },
        thumb = { SliderDefaults.Thumb(interaction, thumbSize = DpSize(4.dp, 44.dp)) },
        track = { SliderDefaults.Track(it, trackCornerSize = 8.dp, modifier = Modifier.height(24.dp)) },
    )
}

/** Icon in a Material shape: the head unit in the lists, the welcome. Decoration only. */
@Composable
fun Badge(
    icon: ImageVector,
    shape: Shape,
    size: androidx.compose.ui.unit.Dp = 48.dp,
) = Surface(Modifier.size(size), shape = shape, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
    Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(size / 2)) }
}
