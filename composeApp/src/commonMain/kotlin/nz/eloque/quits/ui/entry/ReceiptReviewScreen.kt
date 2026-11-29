package nz.eloque.quits.ui.entry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.action_cancel
import nz.eloque.quits.resources.action_ok
import nz.eloque.quits.resources.editor_add_item
import nz.eloque.quits.resources.editor_item_label
import nz.eloque.quits.resources.editor_placeholder_amount
import nz.eloque.quits.resources.editor_remove_item
import nz.eloque.quits.resources.review_all_assigned
import nz.eloque.quits.resources.review_currency_detected
import nz.eloque.quits.resources.review_currency_expense
import nz.eloque.quits.resources.review_currency_from_receipt
import nz.eloque.quits.resources.review_currency_other
import nz.eloque.quits.resources.review_currency_recent
import nz.eloque.quits.resources.review_discard
import nz.eloque.quits.resources.review_discard_title
import nz.eloque.quits.resources.review_done
import nz.eloque.quits.resources.review_everyone
import nz.eloque.quits.resources.review_fees_hint
import nz.eloque.quits.resources.review_had_by
import nz.eloque.quits.resources.review_hint_person
import nz.eloque.quits.resources.review_hint_pick
import nz.eloque.quits.resources.review_matches
import nz.eloque.quits.resources.review_nobody
import nz.eloque.quits.resources.review_nothing
import nz.eloque.quits.resources.review_off_by
import nz.eloque.quits.resources.review_replace
import nz.eloque.quits.resources.review_replace_message
import nz.eloque.quits.resources.review_replace_title
import nz.eloque.quits.resources.review_resize
import nz.eloque.quits.resources.review_title
import nz.eloque.quits.resources.review_total
import nz.eloque.quits.resources.review_unassigned
import nz.eloque.quits.ui.components.CurrencyPickerSheet
import nz.eloque.quits.ui.components.MemberAvatar
import nz.eloque.quits.ui.components.display
import nz.eloque.quits.util.newId
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private const val TOTAL = "total"

/** The receipt photo with what was read on it, where the user checks the lines and says who had what. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptReviewScreen(
    review: ReceiptReview,
    members: List<MemberInput>,
    formCurrency: Currency,
    recentCurrencies: List<Currency>,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
    onCurrency: (Currency) -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmReplace by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var pickCurrency by remember { mutableStateOf(false) }
    var currencyMenu by remember { mutableStateOf(false) }
    var person by remember { mutableStateOf<MemberId?>(null) }
    var currencySeen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    val bitmap = remember(review.image) { runCatching { review.image.decodeToImageBitmap() }.getOrNull() }
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { confirmDiscard = true })

    val tap = { id: String ->
        selected = id
        val who = person
        when {
            review.skipped.any { it.id == id } -> {
                onChange { it.withSkippedAdded(id, who) }
                if (who == null) editing = id
            }
            who != null && review.items.any { it.id == id } -> onChange { it.withPersonToggled(id, who) }
            else -> editing = if (editing == id) null else id
        }
    }
    val suggestions =
        buildList {
            review.detected?.let { add(it to Res.string.review_currency_from_receipt) }
            add(formCurrency to Res.string.review_currency_expense)
            recentCurrencies.forEach { add(it to Res.string.review_currency_recent) }
        }.distinctBy { it.first }
    val detectedOther = review.detected?.takeIf { it != formCurrency && it == review.currency && !currencySeen }

    val windowSize = LocalWindowInfo.current.containerSize
    val wide = windowSize.width > windowSize.height
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            TopAppBar(
                title = { Text(stringResource(Res.string.review_title)) },
                navigationIcon = {
                    IconButton(onClick = { confirmDiscard = true }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.action_cancel))
                    }
                },
                actions = {
                    Box {
                        AssistChip(
                            onClick = {
                                currencySeen = true
                                currencyMenu = true
                            },
                            label = { Text(review.currency.code) },
                            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
                            colors =
                                if (detectedOther != null) {
                                    AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                                } else {
                                    AssistChipDefaults.assistChipColors()
                                },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        DropdownMenu(expanded = currencyMenu, onDismissRequest = { currencyMenu = false }) {
                            suggestions.forEach { (currency, reason) ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text("${currency.code} · ${Currencies.displayName(currency)}")
                                            Note(stringResource(reason), MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    },
                                    onClick = {
                                        currencyMenu = false
                                        onCurrency(currency)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.review_currency_other)) },
                                onClick = {
                                    currencyMenu = false
                                    pickCurrency = true
                                },
                            )
                        }
                    }
                },
            )
            detectedOther?.let { detected ->
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(
                            Res.string.review_currency_detected,
                            Currencies.displayName(detected),
                            Currencies.displayName(formCurrency),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    )
                    TextButton(onClick = { currencySeen = true }) { Text(stringResource(Res.string.action_ok)) }
                }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val panel = @Composable { modifier: Modifier, handle: (@Composable () -> Unit)? ->
                    LinesPanel(
                        review = review,
                        bitmap = bitmap,
                        members = members,
                        person = person,
                        selected = selected,
                        editing = editing,
                        onPerson = {
                            person = if (person == it) null else it
                            editing = null
                        },
                        onEveryone = {
                            person = null
                            onChange { it.withEveryone(members.map { m -> m.id }) }
                        },
                        onTap = tap,
                        onAdd = {
                            val id = newId()
                            onChange { it.withLineAdded(ReviewLine(id, "", "", fee = false, people = setOfNotNull(person))) }
                            selected = id
                            editing = id
                        },
                        onChange = onChange,
                        handle = handle,
                        modifier = modifier,
                    )
                }
                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        ReceiptPhoto(bitmap, review, selected, tap, 0.dp, Modifier.weight(0.45f).fillMaxHeight())
                        panel(Modifier.weight(0.55f).fillMaxHeight(), null)
                    }
                } else {
                    val density = LocalDensity.current
                    val heights = listOf(maxHeight * 0.3f, maxHeight * 0.55f, maxHeight)
                    var panelHeight by remember { mutableStateOf(heights[1]) }
                    val drag =
                        rememberDraggableState { delta ->
                            panelHeight =
                                (panelHeight - with(density) { delta.toDp() }).coerceIn(heights[0], heights[2])
                        }
                    ReceiptPhoto(bitmap, review, selected, tap, panelHeight, Modifier.fillMaxSize())
                    panel(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(panelHeight)) {
                        val resize = stringResource(Res.string.review_resize)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .draggable(drag, Orientation.Vertical)
                                .clickable(onClickLabel = resize) {
                                    panelHeight =
                                        heights.firstOrNull { it > panelHeight + 1.dp } ?: heights[0]
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(
                                    36.dp,
                                    4.dp,
                                ).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outlineVariant),
                            )
                        }
                    }
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val (status, color) =
                    when {
                        review.lines.isEmpty() && review.total.isBlank() ->
                            stringResource(Res.string.review_nothing) to
                                MaterialTheme.colorScheme.error
                        review.items.isEmpty() -> "" to MaterialTheme.colorScheme.onSurface
                        review.unassigned > 0 ->
                            stringResource(Res.string.review_unassigned, review.unassigned) to
                                MaterialTheme.colorScheme.tertiary
                        else -> stringResource(Res.string.review_all_assigned) to MaterialTheme.colorScheme.primary
                    }
                Text(status, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Button(onClick = { if (review.replacesItems) confirmReplace = true else onDone() }, enabled = review.ready) {
                    Text(stringResource(Res.string.review_done))
                }
            }
        }
    }
    if (pickCurrency) CurrencyPickerSheet(onDismiss = { pickCurrency = false }, onSelected = onCurrency)
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(Res.string.review_discard_title)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.review_discard)) } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(Res.string.action_cancel)) } },
        )
    }
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(stringResource(Res.string.review_replace_title)) },
            text = { Text(stringResource(Res.string.review_replace_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReplace = false
                    onDone()
                }) { Text(stringResource(Res.string.review_replace)) }
            },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(Res.string.action_cancel)) } },
        )
    }
}

/** The photo with a box around each line that was read, scrollable past the [bottomPadding] a panel covers. */
@Composable
private fun ReceiptPhoto(
    bitmap: ImageBitmap?,
    review: ReceiptReview,
    selected: String?,
    onTap: (String) -> Unit,
    bottomPadding: Dp,
    modifier: Modifier,
) {
    val item = MaterialTheme.colorScheme.primary
    val fee = MaterialTheme.colorScheme.tertiary
    val total = MaterialTheme.colorScheme.secondary
    val other = MaterialTheme.colorScheme.outline
    val skipped = review.skipped.map { it.id }.toSet()
    val boxes =
        review.skipped.mapNotNull { line -> line.box?.let { Triple(line.id, it, other) } } +
            review.lines.mapNotNull { line -> line.box?.let { Triple(line.id, it, if (line.fee) fee else item) } } +
            listOfNotNull(review.totalBox?.let { Triple(TOTAL, it, total) })
    val scroll = rememberScrollState()
    var view by remember { mutableStateOf(IntSize.Zero) }
    var placed by remember { mutableStateOf(false) }
    val firstTop = boxes.minOfOrNull { it.second.top }
    LaunchedEffect(view, scroll.maxValue) {
        if (!placed && bitmap != null && firstTop != null && scroll.maxValue > 0) {
            scroll.scrollTo((firstTop * view.width / bitmap.width - view.height * 0.1f).toInt())
            placed = true
        }
    }
    Box(
        modifier
            .background(Color(0xFF3A3632))
            .onSizeChanged { view = it }
            .verticalScroll(scroll)
            .padding(bottom = bottomPadding),
    ) {
        bitmap ?: return@Box
        Image(
            bitmap,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                    .drawWithContent {
                        drawContent()
                        val scale = size.width / bitmap.width
                        val pad = 3.dp.toPx()
                        val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                        boxes.forEach { (id, box, color) ->
                            val grow = if (id in skipped) -pad else pad
                            val topLeft = Offset(box.left * scale - grow, box.top * scale - grow)
                            val area = Size((box.right - box.left) * scale + 2 * grow, (box.bottom - box.top) * scale + 2 * grow)
                            if (id in skipped) {
                                drawRect(color, topLeft, area, style = Stroke(1.5.dp.toPx(), pathEffect = dashes))
                            } else {
                                drawRect(color.copy(alpha = if (id == selected) 0.35f else 0.15f), topLeft, area)
                                drawRect(color, topLeft, area, style = Stroke(if (id == selected) 3.dp.toPx() else 1.5.dp.toPx()))
                            }
                        }
                    }.pointerInput(boxes) {
                        detectTapGestures { tap ->
                            val scale = size.width.toFloat() / bitmap.width
                            boxes
                                .filter { (_, box, _) ->
                                    tap.x / scale in box.left..box.right && tap.y / scale in box.top - 8f..box.bottom + 8f
                                }.minByOrNull { (_, box, _) -> abs(tap.y / scale - (box.top + box.bottom) / 2) }
                                ?.let { onTap(it.first) }
                        }
                    },
        )
    }
}

@Composable
private fun LinesPanel(
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    members: List<MemberInput>,
    person: MemberId?,
    selected: String?,
    editing: String?,
    onPerson: (MemberId) -> Unit,
    onEveryone: () -> Unit,
    onTap: (String) -> Unit,
    onAdd: () -> Unit,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
    handle: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    Surface(
        modifier,
        shape = if (handle != null) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RoundedCornerShape(0.dp),
        tonalElevation = 2.dp,
        shadowElevation = if (handle != null) 8.dp else 0.dp,
    ) {
        Column {
            handle?.invoke() ?: Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                members.forEach { member ->
                    FilterChip(
                        selected = person == member.id,
                        onClick = { onPerson(member.id) },
                        label = { Text(member.name) },
                        leadingIcon = { MemberAvatar(member.name, member.id, size = 24.dp) },
                    )
                }
                TextButton(onClick = onEveryone) { Text(stringResource(Res.string.review_everyone)) }
            }
            Text(
                person?.let { id -> stringResource(Res.string.review_hint_person, members.firstOrNull { it.id == id }?.name.orEmpty()) }
                    ?: stringResource(Res.string.review_hint_pick),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val list = rememberLazyListState()
            LaunchedEffect(selected) {
                val index =
                    review.lines.indexOfFirst { it.id == selected }.takeIf { it >= 0 } ?: review.lines.size.takeIf { selected == TOTAL }
                index?.let { list.animateScrollToItem(it) }
            }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp), state = list) {
                items(review.lines, key = { it.id }) { line ->
                    LineCard(
                        line = line,
                        review = review,
                        bitmap = bitmap,
                        members = members,
                        highlighted = line.id == selected || (person != null && person in line.people),
                        editing = line.id == editing,
                        onTap = { onTap(line.id) },
                        onChange = onChange,
                    )
                }
                item {
                    TextButton(onClick = onAdd) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(stringResource(Res.string.editor_add_item), Modifier.padding(start = 8.dp))
                    }
                }
                item(key = TOTAL) { TotalCard(review, bitmap, TOTAL == selected, TOTAL == editing, { onTap(TOTAL) }, onChange) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineCard(
    line: ReviewLine,
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    members: List<MemberInput>,
    highlighted: Boolean,
    editing: Boolean,
    onTap: () -> Unit,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    Surface(
        onClick = onTap,
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bitmap != null && line.box != null) LineCrop(bitmap, line.box)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(line.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(amountText(line.amount, review.currency), style = MaterialTheme.typography.bodyLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    line.fee -> Note(stringResource(Res.string.review_fees_hint), MaterialTheme.colorScheme.onSurfaceVariant)
                    line.people.isEmpty() -> Note(stringResource(Res.string.review_nobody), MaterialTheme.colorScheme.tertiary)
                    else -> members.filter { it.id in line.people }.forEach { MemberAvatar(it.name, it.id, size = 22.dp) }
                }
            }
            if (editing) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = line.label,
                        onValueChange = { value -> onChange { it.withLine(line.id) { l -> l.copy(label = value) } } },
                        placeholder = { Text(stringResource(Res.string.editor_item_label)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    AmountField(line.amount, { value ->
                        onChange { it.withLine(line.id) { l -> l.copy(amount = value) } }
                    }, Modifier.width(120.dp))
                }
                if (!line.fee) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Note(
                            stringResource(Res.string.review_had_by),
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            Modifier.align(Alignment.CenterVertically),
                        )
                        members.forEach { member ->
                            FilterChip(
                                selected = member.id in line.people,
                                onClick = { onChange { it.withPersonToggled(line.id, member.id) } },
                                label = { Text(member.name) },
                                leadingIcon = { MemberAvatar(member.name, member.id, size = 24.dp) },
                            )
                        }
                    }
                }
                TextButton(onClick = { onChange { it.withoutLine(line.id) } }) {
                    Text(stringResource(Res.string.editor_remove_item), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun TotalCard(
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    highlighted: Boolean,
    editing: Boolean,
    onTap: () -> Unit,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    Surface(
        onClick = onTap,
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bitmap != null && review.totalBox != null) LineCrop(bitmap, review.totalBox)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.review_total), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(amountText(review.total, review.currency), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            review.difference()?.takeIf { review.lines.isNotEmpty() }?.let { difference ->
                Note(
                    if (difference.isZero) {
                        stringResource(
                            Res.string.review_matches,
                        )
                    } else {
                        stringResource(Res.string.review_off_by, difference.display())
                    },
                    if (difference.isZero) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            if (editing) AmountField(review.total, { value -> onChange { it.copy(total = value) } }, Modifier.fillMaxWidth())
        }
    }
}

/** The strip of the photo that [box] covers, at a fixed height. */
@Composable
private fun LineCrop(
    bitmap: ImageBitmap,
    box: ImageBox,
) {
    val pad = (box.bottom - box.top) * 0.05f
    val left = (box.left - pad).coerceAtLeast(0f)
    val top = (box.top - pad).coerceAtLeast(0f)
    val right = (box.right + pad).coerceAtMost(bitmap.width.toFloat())
    val bottom = (box.bottom + pad).coerceAtMost(bitmap.height.toFloat())
    if (right <= left || bottom <= top) return
    Canvas(Modifier.fillMaxWidth().height(28.dp).clip(MaterialTheme.shapes.extraSmall)) {
        val scale = minOf(size.height / (bottom - top), size.width / (right - left))
        drawImage(
            bitmap,
            srcOffset = IntOffset(left.toInt(), top.toInt()),
            srcSize = IntSize((right - left).toInt(), (bottom - top).toInt()),
            dstSize = IntSize(((right - left) * scale).toInt(), ((bottom - top) * scale).toInt()),
        )
    }
}

@Composable
private fun Note(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) = Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = modifier)

private fun amountText(
    amount: String,
    currency: Currency,
): String = Money.parse(amount, currency)?.display() ?: amount

@Composable
private fun AmountField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(stringResource(Res.string.editor_placeholder_amount)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}
