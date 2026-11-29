package nz.eloque.quits.ui.entry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.BottomSheetDefaults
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import nz.eloque.quits.resources.editor_item_proportional
import nz.eloque.quits.resources.editor_item_shared_by
import nz.eloque.quits.resources.editor_label_amount
import nz.eloque.quits.resources.editor_remove_item
import nz.eloque.quits.resources.review_action_add
import nz.eloque.quits.resources.review_action_edit
import nz.eloque.quits.resources.review_action_remove
import nz.eloque.quits.resources.review_all_assigned
import nz.eloque.quits.resources.review_check_amounts
import nz.eloque.quits.resources.review_check_lines
import nz.eloque.quits.resources.review_currency_detected
import nz.eloque.quits.resources.review_currency_expense
import nz.eloque.quits.resources.review_currency_from_receipt
import nz.eloque.quits.resources.review_currency_other
import nz.eloque.quits.resources.review_currency_recent
import nz.eloque.quits.resources.review_discard
import nz.eloque.quits.resources.review_discard_changes_title
import nz.eloque.quits.resources.review_discard_title
import nz.eloque.quits.resources.review_done
import nz.eloque.quits.resources.review_everyone
import nz.eloque.quits.resources.review_everyone_all
import nz.eloque.quits.resources.review_everyone_rest
import nz.eloque.quits.resources.review_hint_person
import nz.eloque.quits.resources.review_hint_pick
import nz.eloque.quits.resources.review_keep_currency
import nz.eloque.quits.resources.review_lines_over
import nz.eloque.quits.resources.review_lines_under
import nz.eloque.quits.resources.review_matches
import nz.eloque.quits.resources.review_mismatch_message
import nz.eloque.quits.resources.review_mismatch_title
import nz.eloque.quits.resources.review_nobody
import nz.eloque.quits.resources.review_nothing
import nz.eloque.quits.resources.review_replace
import nz.eloque.quits.resources.review_replace_message
import nz.eloque.quits.resources.review_replace_title
import nz.eloque.quits.resources.review_resize
import nz.eloque.quits.resources.review_skipped
import nz.eloque.quits.resources.review_tap_to_add
import nz.eloque.quits.resources.review_title
import nz.eloque.quits.resources.review_total
import nz.eloque.quits.resources.review_total_only
import nz.eloque.quits.resources.review_unassigned
import nz.eloque.quits.resources.review_use_lines
import nz.eloque.quits.ui.components.CurrencyPickerSheet
import nz.eloque.quits.ui.components.MemberAvatar
import nz.eloque.quits.ui.components.currencyLabel
import nz.eloque.quits.ui.components.display
import nz.eloque.quits.util.newId
import org.jetbrains.compose.resources.StringResource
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
    replacesItems: Boolean,
    reopened: Boolean,
    edited: Boolean,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
    onCurrency: (Currency) -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmReplace by remember { mutableStateOf(false) }
    var confirmMismatch by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var pickCurrency by remember { mutableStateOf(false) }
    var currencyMenu by remember { mutableStateOf(false) }
    var person by remember { mutableStateOf<MemberId?>(null) }
    var currencySeen by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var scrollRequest by remember { mutableStateOf(0) }
    val bitmap by produceState<ImageBitmap?>(null, review.image) {
        value = withContext(Dispatchers.Default) { runCatching { review.image.decodeToImageBitmap() }.getOrNull() }
    }
    val close = { if (edited) confirmDiscard = true else onDismiss() }
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = close)

    val jumpTo = { id: String ->
        selected = id
        scrollRequest++
    }
    val tap = { id: String, fromPhoto: Boolean ->
        if (fromPhoto) jumpTo(id) else selected = id
        val who = person
        when {
            review.tapped(id, who) == null -> editing = if (editing == id) null else id
            review.skipped.any { it.id == id } -> {
                onChange { it.tapped(id, who) ?: it }
                editing = id
            }
            else -> onChange { it.tapped(id, who) ?: it }
        }
    }
    val apply = { if (replacesItems) confirmReplace = true else onDone() }
    val mismatch = review.difference()?.takeIf { !it.isZero && review.items.isNotEmpty() }
    val suggestions =
        buildList {
            review.detected?.let { add(it to Res.string.review_currency_from_receipt) }
            add(formCurrency to Res.string.review_currency_expense)
            recentCurrencies.forEach { add(it to Res.string.review_currency_recent) }
        }.distinctBy { it.first }
    val detectedOther = review.detected?.takeIf { it != formCurrency && it == review.currency && !currencySeen }
    val colors = MaterialTheme.colorScheme
    val chipColor = if (detectedOther != null) colors.tertiaryContainer else Color.Transparent

    val windowSize = LocalWindowInfo.current.containerSize
    val wide = windowSize.width > windowSize.height
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            TopAppBar(
                title = { Text(stringResource(Res.string.review_title)) },
                navigationIcon = {
                    IconButton(onClick = close) {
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
                            colors = AssistChipDefaults.assistChipColors(containerColor = chipColor),
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        DropdownMenu(expanded = currencyMenu, onDismissRequest = { currencyMenu = false }) {
                            suggestions.forEach { (currency, reason) ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(currencyLabel(currency))
                                            Note(stringResource(reason), colors.onSurfaceVariant)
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
                Column(Modifier.fillMaxWidth().background(colors.tertiaryContainer).padding(start = 16.dp, end = 4.dp)) {
                    Text(
                        stringResource(
                            Res.string.review_currency_detected,
                            Currencies.displayName(detected),
                            Currencies.displayName(formCurrency),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onTertiaryContainer,
                        modifier = Modifier.padding(top = 8.dp, end = 12.dp),
                    )
                    Row(Modifier.align(Alignment.End)) {
                        TextButton(onClick = {
                            currencySeen = true
                            onCurrency(formCurrency)
                        }) { Text(stringResource(Res.string.review_keep_currency, formCurrency.code)) }
                        TextButton(onClick = { currencySeen = true }) { Text(stringResource(Res.string.action_ok)) }
                    }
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
                        scrollRequest = scrollRequest,
                        onPerson = {
                            person = if (person == it) null else it
                            selected = null
                            editing = null
                        },
                        onEveryone = { onlyUnassigned ->
                            person = null
                            onChange { it.withEveryone(members.map { m -> m.id }, onlyUnassigned) }
                        },
                        onTap = { tap(it, false) },
                        onAdd = {
                            val id = newId()
                            onChange { it.withLineAdded(ReviewLine(id, "", "", fee = false, people = setOfNotNull(person))) }
                            jumpTo(id)
                            editing = id
                        },
                        onChange = onChange,
                        handle = handle,
                        modifier = modifier,
                    )
                }
                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        ReceiptPhoto(bitmap, review, selected, { tap(it, true) }, 0.dp, Modifier.weight(0.45f).fillMaxHeight())
                        panel(Modifier.weight(0.55f).fillMaxHeight(), null)
                    }
                } else {
                    val density = LocalDensity.current
                    val heights = listOf(maxHeight * 0.3f, maxHeight * 0.55f, maxHeight)
                    var panelHeight by remember { mutableStateOf(heights[1]) }
                    val drag =
                        rememberDraggableState { delta ->
                            panelHeight = (panelHeight - with(density) { delta.toDp() }).coerceIn(heights[0], heights[2])
                        }
                    ReceiptPhoto(bitmap, review, selected, { tap(it, true) }, panelHeight, Modifier.fillMaxSize())
                    panel(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(panelHeight)) {
                        val resize = stringResource(Res.string.review_resize)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .draggable(drag, Orientation.Vertical)
                                .clickable(onClickLabel = resize) {
                                    panelHeight =
                                        heights.firstOrNull { it > panelHeight + 1.dp } ?: heights[0]
                                }
                                .semantics { contentDescription = resize },
                            contentAlignment = Alignment.Center,
                        ) { BottomSheetDefaults.DragHandle() }
                    }
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val unreadable =
                    review.unreadable.map { it.id } +
                        listOfNotNull(TOTAL.takeIf { review.items.isEmpty() && Money.parse(review.total, review.currency) == null })
                val unassigned = review.unassigned
                val (status, color, target) =
                    when {
                        review.lines.isEmpty() && review.total.isBlank() ->
                            Triple(
                                stringResource(Res.string.review_nothing),
                                colors.error,
                                null,
                            )
                        unreadable.isNotEmpty() ->
                            Triple(
                                stringResource(Res.string.review_check_amounts, unreadable.size),
                                colors.error,
                                unreadable.first(),
                            )
                        review.items.isEmpty() -> Triple(stringResource(Res.string.review_total_only), colors.onSurfaceVariant, null)
                        unassigned.isNotEmpty() ->
                            Triple(
                                stringResource(Res.string.review_unassigned, unassigned.size),
                                colors.tertiary,
                                unassigned.first().id,
                            )
                        else -> Triple(stringResource(Res.string.review_all_assigned), colors.primary, null)
                    }
                Text(
                    status,
                    color = color,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier =
                        Modifier.weight(1f).then(
                            if (target !=
                                null
                            ) {
                                Modifier.clickable(role = Role.Button) { jumpTo(target) }
                            } else {
                                Modifier
                            },
                        ),
                )
                Button(onClick = { if (mismatch != null) confirmMismatch = true else apply() }, enabled = review.ready) {
                    Text(stringResource(Res.string.review_done))
                }
            }
        }
    }
    if (pickCurrency) CurrencyPickerSheet(onDismiss = { pickCurrency = false }, onSelected = onCurrency)
    if (confirmDiscard) {
        Confirm(
            title = stringResource(if (reopened) Res.string.review_discard_changes_title else Res.string.review_discard_title),
            text = null,
            confirm = stringResource(Res.string.review_discard),
            onConfirm = onDismiss,
            dismiss = stringResource(Res.string.action_cancel),
        ) { confirmDiscard = false }
    }
    if (confirmMismatch && mismatch != null) {
        val total = Money.parse(review.total, review.currency) ?: mismatch
        Confirm(
            title = stringResource(Res.string.review_mismatch_title),
            text = stringResource(Res.string.review_mismatch_message, (total - mismatch).display(), total.display()),
            confirm = stringResource(Res.string.review_use_lines),
            onConfirm = {
                confirmMismatch = false
                apply()
            },
            dismiss = stringResource(Res.string.review_check_lines),
        ) {
            confirmMismatch = false
            jumpTo(TOTAL)
        }
    }
    if (confirmReplace) {
        Confirm(
            title = stringResource(Res.string.review_replace_title),
            text = stringResource(Res.string.review_replace_message),
            confirm = stringResource(Res.string.review_replace),
            onConfirm = {
                confirmReplace = false
                onDone()
            },
            dismiss = stringResource(Res.string.action_cancel),
        ) { confirmReplace = false }
    }
}

@Composable
private fun Confirm(
    title: String,
    text: String?,
    confirm: String,
    onConfirm: () -> Unit,
    dismiss: String,
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = text?.let { { Text(it) } },
    confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss) } },
)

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinesPanel(
    review: ReceiptReview,
    bitmap: ImageBitmap?,
    members: List<MemberInput>,
    person: MemberId?,
    selected: String?,
    editing: String?,
    scrollRequest: Int,
    onPerson: (MemberId) -> Unit,
    onEveryone: (onlyUnassigned: Boolean) -> Unit,
    onTap: (String) -> Unit,
    onAdd: () -> Unit,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
    handle: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    var everyoneMenu by remember { mutableStateOf(false) }
    var showSkipped by remember { mutableStateOf(false) }
    val personName = members.firstOrNull { it.id == person }?.name
    Surface(
        modifier,
        shape = if (handle != null) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RoundedCornerShape(0.dp),
        tonalElevation = 2.dp,
        shadowElevation = if (handle != null) 8.dp else 0.dp,
    ) {
        Column {
            handle?.invoke() ?: Spacer(Modifier.height(8.dp))
            if (review.items.isNotEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    members.forEach { member -> PersonChip(member, person == member.id) { onPerson(member.id) } }
                    Box(Modifier.align(Alignment.CenterVertically)) {
                        TextButton(onClick = {
                            if (review.items.any { it.people.isNotEmpty() }) everyoneMenu = true else onEveryone(false)
                        }) { Text(stringResource(Res.string.review_everyone)) }
                        DropdownMenu(expanded = everyoneMenu, onDismissRequest = { everyoneMenu = false }) {
                            if (review.unassigned.isNotEmpty()) {
                                DropdownMenuItem(text = { Text(stringResource(Res.string.review_everyone_rest)) }, onClick = {
                                    everyoneMenu = false
                                    onEveryone(true)
                                })
                            }
                            DropdownMenuItem(text = { Text(stringResource(Res.string.review_everyone_all)) }, onClick = {
                                everyoneMenu = false
                                onEveryone(false)
                            })
                        }
                    }
                }
                if (personName != null || review.items.none { it.people.isNotEmpty() }) {
                    Text(
                        personName?.let {
                            stringResource(Res.string.review_hint_person, it)
                        } ?: stringResource(Res.string.review_hint_pick),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            val list = rememberLazyListState()
            LaunchedEffect(scrollRequest) {
                val index = if (selected == TOTAL) review.lines.size + 1 else review.lines.indexOfFirst { it.id == selected }
                if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.animateScrollToItem(index)
            }
            val add = personName?.let { stringResource(Res.string.review_action_add, it) }
            val remove = personName?.let { stringResource(Res.string.review_action_remove, it) }
            val edit = stringResource(Res.string.review_action_edit)
            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp), state = list) {
                items(review.lines, key = { it.id }) { line ->
                    ReviewCard(
                        bitmap = bitmap,
                        box = line.box,
                        label = line.label,
                        amount = amountText(line.amount, review.currency),
                        highlighted = line.id == selected || (person != null && person in line.people),
                        tapLabel =
                            if (person == null || line.fee) {
                                edit
                            } else if (person in line.people) {
                                remove
                            } else {
                                add
                            },
                        onTap = { onTap(line.id) },
                    ) {
                        LineDetails(line, members, review.currency, line.id == editing, onChange)
                    }
                }
                item {
                    TextButton(onClick = onAdd) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(stringResource(Res.string.editor_add_item), Modifier.padding(start = 8.dp))
                    }
                }
                item(key = TOTAL) {
                    ReviewCard(
                        bitmap = bitmap,
                        box = review.totalBox,
                        label = stringResource(Res.string.review_total),
                        amount = amountText(review.total, review.currency),
                        highlighted = selected == TOTAL,
                        tapLabel = edit,
                        onTap = { onTap(TOTAL) },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    ) {
                        review.difference()?.takeIf { review.lines.isNotEmpty() }?.let { difference ->
                            val over = Money(abs(difference.minorUnits), difference.currency).display()
                            Note(
                                when {
                                    difference.isZero -> stringResource(Res.string.review_matches)
                                    difference.isNegative -> stringResource(Res.string.review_lines_over, over)
                                    else -> stringResource(Res.string.review_lines_under, over)
                                },
                                if (difference.isZero) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                        }
                        if (editing == TOTAL) {
                            Field(review.total, { value ->
                                onChange { it.copy(total = value) }
                            }, Res.string.review_total, review.currency, Modifier.fillMaxWidth())
                        }
                    }
                }
                if (review.skipped.isNotEmpty()) {
                    item {
                        TextButton(onClick = { showSkipped = !showSkipped }) {
                            Text(stringResource(Res.string.review_skipped, review.skipped.size))
                            Icon(if (showSkipped) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                        }
                    }
                }
                if (showSkipped) {
                    items(review.skipped.sortedBy { it.box?.top }, key = { it.id }) { line ->
                        ReviewCard(bitmap, line.box, line.label, amountText(line.amount, review.currency), false, null, {
                            onTap(line.id)
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Note(stringResource(Res.string.review_tap_to_add), MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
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
        onClick = onTap,
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
        modifier =
            Modifier.fillMaxWidth().padding(vertical = 2.dp).semantics {
                if (tapLabel != null) {
                    onClick(label = tapLabel) {
                        onTap()
                        true
                    }
                }
            },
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
    line: ReviewLine,
    members: List<MemberInput>,
    currency: Currency,
    editing: Boolean,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    val had = members.filter { it.id in line.people }
    FlowRow(
        Modifier.semantics(mergeDescendants = true) { contentDescription = had.joinToString { it.name } },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            line.fee -> Note(stringResource(Res.string.editor_item_proportional), MaterialTheme.colorScheme.onSurfaceVariant)
            had.isEmpty() -> Note(stringResource(Res.string.review_nobody), MaterialTheme.colorScheme.tertiary)
            members.size > 1 && had.size == members.size ->
                Note(
                    stringResource(Res.string.review_everyone),
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            else -> had.forEach { MemberAvatar(it.name, it.id, size = 22.dp) }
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
        selected = line.fee,
        onClick = { onChange { it.withLine(line.id) { l -> l.copy(fee = !l.fee) } } },
        label = { Text(stringResource(Res.string.editor_item_proportional)) },
    )
    if (!line.fee) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Note(
                stringResource(Res.string.editor_item_shared_by),
                MaterialTheme.colorScheme.onSurfaceVariant,
                Modifier.align(Alignment.CenterVertically),
            )
            members.forEach { member ->
                PersonChip(member, member.id in line.people) { onChange { it.withPersonToggled(line.id, member.id) } }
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
    isError = currency != null && value.isNotBlank() && Money.parse(value, currency) == null,
    keyboardOptions = if (currency != null) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
    modifier = modifier,
)
