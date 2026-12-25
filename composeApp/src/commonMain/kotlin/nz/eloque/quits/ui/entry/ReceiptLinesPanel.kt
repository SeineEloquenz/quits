package nz.eloque.quits.ui.entry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.quantityOf
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.editor_add_item
import nz.eloque.quits.resources.editor_item_label
import nz.eloque.quits.resources.editor_item_proportional
import nz.eloque.quits.resources.editor_item_shared_by
import nz.eloque.quits.resources.editor_label_amount
import nz.eloque.quits.resources.editor_remove_item
import nz.eloque.quits.resources.review_action_add
import nz.eloque.quits.resources.review_action_edit
import nz.eloque.quits.resources.review_action_remove
import nz.eloque.quits.resources.review_everyone
import nz.eloque.quits.resources.review_everyone_all
import nz.eloque.quits.resources.review_everyone_rest
import nz.eloque.quits.resources.review_hint_person
import nz.eloque.quits.resources.review_hint_pick
import nz.eloque.quits.resources.review_items_over
import nz.eloque.quits.resources.review_items_under
import nz.eloque.quits.resources.review_matches
import nz.eloque.quits.resources.review_nobody
import nz.eloque.quits.resources.review_skipped
import nz.eloque.quits.resources.review_split
import nz.eloque.quits.resources.review_tap_to_add
import nz.eloque.quits.resources.review_total
import nz.eloque.quits.resources.review_total_computed
import nz.eloque.quits.ui.components.MemberAvatar
import nz.eloque.quits.ui.components.display
import nz.eloque.quits.util.newId
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private const val ADD_ITEM = "add"

/** The lines read on the receipt with who had them. A [handle] makes it a sheet that can be resized. */
@Composable
internal fun ReceiptLinesPanel(
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    members: List<MemberInput>,
    selection: ReviewSelection,
    onTap: (String) -> Unit,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
    handle: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var showSkipped by rememberSaveable { mutableStateOf(false) }
    val person = members.firstOrNull { it.id == selection.person }
    val lines = review.lines.associateBy { it.id }
    val rows = review.lines.map { it.id } + ADD_ITEM + RECEIPT_TOTAL
    val list = rememberLazyListState()
    LaunchedEffect(selection.scrollRequest) {
        val index = rows.indexOf(selection.selected)
        val end = list.layoutInfo.viewportEndOffset
        val visible = list.layoutInfo.visibleItemsInfo.any { it.index == index && it.offset >= 0 && it.offset + it.size / 2 <= end }
        if (index >= 0 && !visible) list.animateScrollToItem(index)
    }
    Surface(
        modifier,
        shape = if (handle != null) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RectangleShape,
        tonalElevation = 2.dp,
        shadowElevation = if (handle != null) 8.dp else 0.dp,
    ) {
        Column {
            handle?.invoke() ?: Spacer(Modifier.height(8.dp))
            if (review.itemized) {
                PeopleRow(review, members, selection, onChange)
                if (person != null || review.unassigned.size == review.items.size) {
                    Note(
                        person?.let { stringResource(Res.string.review_hint_person, it.name) }
                            ?: stringResource(Res.string.review_hint_pick),
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp), state = list) {
                items(rows, key = { it }) { id ->
                    when (id) {
                        ADD_ITEM -> AddItemButton(selection, onChange)
                        RECEIPT_TOTAL -> TotalCard(review, bitmap, selection, onTap = { onTap(id) }, onChange)
                        else -> LineCard(lines.getValue(id), review, bitmap, members, selection, onTap = { onTap(id) }, onChange)
                    }
                }
                if (review.skipped.isEmpty()) return@LazyColumn
                item {
                    TextButton(onClick = { showSkipped = !showSkipped }) {
                        Text(stringResource(Res.string.review_skipped, review.skipped.size))
                        Icon(if (showSkipped) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                    }
                }
                if (!showSkipped) return@LazyColumn
                items(review.skipped.sortedBy { review.boxes[it.id]?.top }, key = { it.id }) { line ->
                    SkippedCard(line, review, bitmap, onTap = { onTap(line.id) })
                }
            }
        }
    }
}

/** The members, to pick whose lines to tap, and a shortcut that gives everyone a share. */
@Composable
private fun PeopleRow(
    review: ReceiptReview,
    members: List<MemberInput>,
    selection: ReviewSelection,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }

    fun everyone(onlyUnassigned: Boolean) {
        menu = false
        selection.person = null
        onChange { it.withEveryone(members.map { member -> member.id }, onlyUnassigned) }
    }
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            members.forEach { member -> PersonChip(member, member.id == selection.person) { selection.togglePerson(member.id) } }
        }
        Box {
            TextButton(onClick = { if (review.unassigned.size < review.items.size) menu = true else everyone(onlyUnassigned = false) }) {
                Text(stringResource(Res.string.review_everyone))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (review.unassigned.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.review_everyone_rest)) },
                        onClick = { everyone(onlyUnassigned = true) },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.review_everyone_all)) },
                    onClick = { everyone(onlyUnassigned = false) },
                )
            }
        }
    }
}

@Composable
private fun LineCard(
    line: ItemInput,
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    members: List<MemberInput>,
    selection: ReviewSelection,
    onTap: () -> Unit,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    val person = members.firstOrNull { it.id == selection.person }
    val hasIt = person != null && person.id in line.participants
    ReviewCard(
        bitmap = bitmap,
        box = review.boxes[line.id],
        label = line.label,
        amount = amountText(line.amount, review.currency),
        highlighted = line.id == selection.selected || hasIt,
        tapLabel =
            when {
                person == null || line.proportional -> stringResource(Res.string.review_action_edit)
                hasIt -> stringResource(Res.string.review_action_remove, person.name)
                else -> stringResource(Res.string.review_action_add, person.name)
            },
        onTap = onTap,
    ) {
        LineDetails(line, members, review.currency, line.id == selection.editing, onChange)
    }
}

@Composable
private fun AddItemButton(
    selection: ReviewSelection,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    val focus = LocalFocusManager.current
    TextButton(onClick = {
        // The list would follow the focused button and scroll past the new line.
        focus.clearFocus()
        val line = ItemInput(newId(), participants = setOfNotNull(selection.person))
        onChange { it.withLineAdded(line) }
        selection.select(line.id)
        selection.editing = line.id
    }) {
        Icon(Icons.Default.Add, contentDescription = null)
        Text(stringResource(Res.string.editor_add_item), Modifier.padding(start = 8.dp))
    }
}

/** The receipt's total and how the lines compare with it. */
@Composable
private fun TotalCard(
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    selection: ReviewSelection,
    onTap: () -> Unit,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) = ReviewCard(
    bitmap = bitmap,
    box = review.totalBox,
    label = stringResource(Res.string.review_total),
    amount = amountText(review.total, review.currency),
    highlighted = selection.selected == RECEIPT_TOTAL,
    tapLabel = stringResource(Res.string.review_action_edit),
    onTap = onTap,
    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
) {
    val colors = MaterialTheme.colorScheme
    review.difference()?.takeIf { review.lines.isNotEmpty() }?.let { difference ->
        val off = Money(abs(difference.minorUnits), difference.currency).display()
        when {
            difference.isNegative -> Note(stringResource(Res.string.review_items_over, off), colors.error)
            !difference.isZero -> Note(stringResource(Res.string.review_items_under, off), colors.error)
            review.totalUnconfirmed -> Note(stringResource(Res.string.review_total_computed), colors.tertiary)
            else -> Note(stringResource(Res.string.review_matches), colors.onSurfaceVariant)
        }
    }
    if (selection.editing == RECEIPT_TOTAL) {
        Field(review.total, { value ->
            onChange { it.copy(total = value) }
        }, Res.string.review_total, review.currency, Modifier.fillMaxWidth())
    }
}

/** A line that was read but left out, which a tap adds as an item. */
@Composable
private fun SkippedCard(
    line: ItemInput,
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    onTap: () -> Unit,
) = ReviewCard(
    bitmap = bitmap,
    box = review.boxes[line.id],
    label = line.label,
    amount = amountText(line.amount, review.currency),
    highlighted = false,
    tapLabel = null,
    onTap = onTap,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Note(stringResource(Res.string.review_tap_to_add), MaterialTheme.colorScheme.primary)
    }
}

/** A tappable line of the receipt with its strip of the photo, its [label] and [amount], and [content] below. */
@Composable
private fun ReviewCard(
    bitmap: ImageBitmap?,
    box: ImageBox?,
    label: String,
    amount: String,
    highlighted: Boolean,
    tapLabel: String?,
    onTap: () -> Unit,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClickLabel = tapLabel, onClick = onTap),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bitmap != null && box != null) LineCrop(bitmap, box)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, style = style, modifier = Modifier.weight(1f))
                Text(amount, style = style)
            }
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineDetails(
    line: ItemInput,
    members: List<MemberInput>,
    currency: Currency,
    editing: Boolean,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    val had = members.filter { it.id in line.participants }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            line.proportional -> Note(stringResource(Res.string.editor_item_proportional), MaterialTheme.colorScheme.onSurfaceVariant)
            had.isEmpty() -> Note(stringResource(Res.string.review_nobody), MaterialTheme.colorScheme.tertiary)
            members.size > 1 && had.size == members.size ->
                Note(stringResource(Res.string.review_everyone), MaterialTheme.colorScheme.onSurfaceVariant)
            else ->
                Row(
                    Modifier.semantics(mergeDescendants = true) { contentDescription = had.joinToString { it.name } },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) { had.forEach { MemberAvatar(it.name, it.id, size = 22.dp) } }
        }
    }
    val quantity = quantityOf(line.label)
    if (quantity > 1 && !line.proportional && Money.parse(line.amount, currency) != null) {
        TextButton(onClick = { onChange { it.withLineSplit(line.id) } }) {
            Text(stringResource(Res.string.review_split, quantity))
        }
    }
    if (!editing) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(line.label, { value ->
            onChange { it.withLine(line.id) { l -> l.copy(label = value) } }
        }, Res.string.editor_item_label, null, Modifier.weight(1f))
        Field(line.amount, { value ->
            onChange { it.withLine(line.id) { l -> l.copy(amount = value) } }
        }, Res.string.editor_label_amount, currency, Modifier.width(128.dp))
    }
    FilterChip(
        selected = line.proportional,
        onClick = { onChange { it.withLine(line.id) { l -> l.copy(proportional = !l.proportional) } } },
        label = { Text(stringResource(Res.string.editor_item_proportional)) },
    )
    if (!line.proportional) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Note(
                stringResource(Res.string.editor_item_shared_by),
                MaterialTheme.colorScheme.onSurfaceVariant,
                Modifier.align(Alignment.CenterVertically),
            )
            members.forEach { member ->
                PersonChip(member, member.id in line.participants) { onChange { it.withPersonToggled(line.id, member.id) } }
            }
        }
    }
    TextButton(onClick = { onChange { it.withoutLine(line.id) } }) {
        Text(stringResource(Res.string.editor_remove_item), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun PersonChip(
    member: MemberInput,
    selected: Boolean,
    onClick: () -> Unit,
) = FilterChip(
    selected = selected,
    onClick = onClick,
    label = { Text(member.name) },
    leadingIcon = { MemberAvatar(member.name, member.id, size = 24.dp) },
)

@Composable
private fun Note(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) = Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = modifier)

internal fun amountText(
    amount: String,
    currency: Currency,
): String = Money.parse(amount, currency)?.display() ?: amount

@Composable
private fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: StringResource,
    currency: Currency?,
    modifier: Modifier,
) = OutlinedTextField(
    value = value,
    onValueChange = onValueChange,
    label = { Text(stringResource(label)) },
    singleLine = true,
    isError = currency != null && value.isNotBlank() && Money.parse(value, currency)?.isZero != false,
    keyboardOptions = if (currency != null) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
    modifier = modifier,
)
