package nz.eloque.quits.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nz.eloque.compose_kit.scaffold.AppScaffold
import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.action_cancel
import nz.eloque.quits.resources.action_ok
import nz.eloque.quits.resources.editor_remaining_done
import nz.eloque.quits.resources.review_check_again
import nz.eloque.quits.resources.review_check_amounts
import nz.eloque.quits.resources.review_continue
import nz.eloque.quits.resources.review_currency_detected
import nz.eloque.quits.resources.review_discard
import nz.eloque.quits.resources.review_discard_changes_title
import nz.eloque.quits.resources.review_discard_title
import nz.eloque.quits.resources.review_done
import nz.eloque.quits.resources.review_keep_currency
import nz.eloque.quits.resources.review_mismatch_message
import nz.eloque.quits.resources.review_mismatch_title
import nz.eloque.quits.resources.review_nothing
import nz.eloque.quits.resources.review_replace
import nz.eloque.quits.resources.review_replace_message
import nz.eloque.quits.resources.review_replace_title
import nz.eloque.quits.resources.review_reread_message
import nz.eloque.quits.resources.review_resize
import nz.eloque.quits.resources.review_rotate
import nz.eloque.quits.resources.review_title
import nz.eloque.quits.resources.review_total_only
import nz.eloque.quits.resources.review_unassigned
import nz.eloque.quits.resources.review_unconfirmed_message
import nz.eloque.quits.resources.review_unconfirmed_title
import nz.eloque.quits.ui.components.CurrencyPickerSheet
import nz.eloque.quits.ui.components.display
import nz.eloque.quits.util.decodeTurned
import org.jetbrains.compose.resources.stringResource

private sealed interface ReviewDialog {
    data object PickCurrency : ReviewDialog

    data object Discard : ReviewDialog

    /** Before [action] reads the photo again. */
    data class Reread(
        val action: () -> Unit,
    ) : ReviewDialog

    data object Mismatch : ReviewDialog

    data object UnconfirmedTotal : ReviewDialog

    data object Replace : ReviewDialog
}

/** The receipt photo with what was read on it, where the user checks the lines and says who had what. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptReviewScreen(
    review: ReceiptReview,
    members: List<MemberInput>,
    formCurrency: Currency,
    replacesItems: Boolean,
    edited: Boolean,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
    onCurrency: (Currency) -> Unit,
    onRotate: () -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val selection = rememberSaveable(saver = ReviewSelection.Saver) { ReviewSelection() }
    var dialog by remember { mutableStateOf<ReviewDialog?>(null) }
    var currencySeen by rememberSaveable { mutableStateOf(false) }
    val bitmap by produceState<ImageBitmap?>(null, review.image, review.quarterTurns) {
        value = withContext(Dispatchers.Default) { runCatching { decodeTurned(review.image, review.quarterTurns) }.getOrNull() }
    }
    val mismatch = review.difference()?.takeIf { !it.isZero && review.itemized }

    fun close() = if (edited) dialog = ReviewDialog.Discard else onDismiss()

    fun apply() = if (replacesItems) dialog = ReviewDialog.Replace else onDone()

    fun reread(action: () -> Unit) = if (edited) dialog = ReviewDialog.Reread(action) else action()

    fun switchCurrency(currency: Currency) = if (review.keepsAmountsIn(currency)) onCurrency(currency) else reread { onCurrency(currency) }

    fun tap(id: String) {
        val person = selection.person
        selection.select(id)
        when {
            review.skipped.any { it.id == id } -> selection.editing = id
            review.tapped(id, person) == null -> selection.editing = id.takeIf { it != selection.editing }
        }
        if (review.tapped(id, person) != null) onChange { it.tapped(id, person) ?: it }
    }

    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = ::close)
    AppScaffold(
        title = { Text(stringResource(Res.string.review_title)) },
        navigationIcon = {
            IconButton(onClick = ::close) {
                Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.action_cancel))
            }
        },
        actions = {
            IconButton(onClick = { reread(onRotate) }) {
                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = stringResource(Res.string.review_rotate))
            }
            AssistChip(
                onClick = {
                    currencySeen = true
                    dialog = ReviewDialog.PickCurrency
                },
                label = { Text(review.currency.code) },
                trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
                modifier = Modifier.padding(end = 8.dp),
            )
        },
        bottomBar = {
            StatusBar(
                status = review.status,
                ready = review.ready,
                onNext = selection::select,
                onDone = {
                    when {
                        mismatch != null -> dialog = ReviewDialog.Mismatch
                        review.totalUnconfirmed -> dialog = ReviewDialog.UnconfirmedTotal
                        else -> apply()
                    }
                },
            )
        },
        contentHorizontalPadding = 0.dp,
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            if (review.detected == review.currency && review.currency != formCurrency && !currencySeen) {
                CurrencyNotice(
                    detected = review.currency,
                    formCurrency = formCurrency,
                    onKeep = {
                        currencySeen = true
                        switchCurrency(formCurrency)
                    },
                    onAccept = { currencySeen = true },
                )
            }
            PhotoAndLines(
                photo = { modifier, covered -> ReceiptPhoto(bitmap, review, selection.selected, ::tap, covered, modifier) },
                lines = { modifier, handle ->
                    ReceiptLinesPanel(review, bitmap, members, selection, ::tap, onChange, handle, modifier)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
    when (val open = dialog) {
        null -> Unit
        ReviewDialog.PickCurrency ->
            CurrencyPickerSheet(
                // Also called after a selection, which may have opened another dialog.
                onDismiss = { if (dialog == ReviewDialog.PickCurrency) dialog = null },
                onSelected = ::switchCurrency,
            )
        ReviewDialog.Discard ->
            Confirm(
                title = stringResource(Res.string.review_discard_title),
                text = null,
                confirm = stringResource(Res.string.review_discard),
                onConfirm = onDismiss,
            ) { dialog = null }
        is ReviewDialog.Reread ->
            Confirm(
                title = stringResource(Res.string.review_discard_changes_title),
                text = stringResource(Res.string.review_reread_message),
                confirm = stringResource(Res.string.review_discard),
                onConfirm = {
                    dialog = null
                    open.action()
                },
            ) { dialog = null }
        ReviewDialog.Mismatch ->
            Confirm(
                title = stringResource(Res.string.review_mismatch_title),
                text =
                    Money.parse(review.total, review.currency)?.let { total ->
                        val lines = total - (mismatch ?: Money.zero(total.currency))
                        stringResource(Res.string.review_mismatch_message, lines.display(), total.display())
                    },
                confirm = stringResource(Res.string.review_continue),
                onConfirm = {
                    dialog = null
                    apply()
                },
                dismiss = stringResource(Res.string.review_check_again),
            ) {
                dialog = null
                selection.select(RECEIPT_TOTAL)
            }
        ReviewDialog.UnconfirmedTotal ->
            Confirm(
                title = stringResource(Res.string.review_unconfirmed_title),
                text = stringResource(Res.string.review_unconfirmed_message, amountText(review.total, review.currency)),
                confirm = stringResource(Res.string.review_continue),
                onConfirm = {
                    dialog = null
                    apply()
                },
                dismiss = stringResource(Res.string.review_check_again),
            ) {
                dialog = null
                selection.select(RECEIPT_TOTAL)
            }
        ReviewDialog.Replace ->
            Confirm(
                title = stringResource(Res.string.review_replace_title),
                text = stringResource(Res.string.review_replace_message),
                confirm = stringResource(Res.string.review_replace),
                onConfirm = onDone,
            ) { dialog = null }
    }
}

/** Says that the receipt is in another currency than the expense. */
@Composable
private fun CurrencyNotice(
    detected: Currency,
    formCurrency: Currency,
    onKeep: () -> Unit,
    onAccept: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(start = 16.dp, end = 4.dp)) {
        Text(
            stringResource(
                Res.string.review_currency_detected,
                Currencies.displayName(detected),
                Currencies.displayName(formCurrency),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(top = 8.dp, end = 12.dp),
        )
        Row(Modifier.align(Alignment.End)) {
            TextButton(onClick = onKeep) { Text(stringResource(Res.string.review_keep_currency, formCurrency.code)) }
            TextButton(onClick = onAccept) { Text(stringResource(Res.string.action_ok)) }
        }
    }
}

/** Side by side in a wide window. Otherwise [lines] cover the bottom of the [photo], up to a height set at their handle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoAndLines(
    photo: @Composable (modifier: Modifier, covered: Dp) -> Unit,
    lines: @Composable (modifier: Modifier, handle: (@Composable () -> Unit)?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val window = LocalWindowInfo.current.containerSize
    if (window.width > window.height) {
        Row(modifier.fillMaxWidth()) {
            photo(Modifier.weight(0.45f).fillMaxHeight(), 0.dp)
            lines(Modifier.weight(0.55f).fillMaxHeight(), null)
        }
        return
    }
    BoxWithConstraints(modifier) {
        var share by rememberSaveable { mutableFloatStateOf(PANEL_SHARES[1]) }
        val height = constraints.maxHeight
        val drag = rememberDraggableState { share = (share - it / height).coerceIn(PANEL_SHARES.first(), PANEL_SHARES.last()) }
        photo(Modifier.fillMaxSize(), maxHeight * share)
        lines(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight * share)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .draggable(drag, Orientation.Vertical)
                    .clickable(onClickLabel = stringResource(Res.string.review_resize)) {
                        share = PANEL_SHARES.firstOrNull { it > share + 0.01f } ?: PANEL_SHARES.first()
                    },
                contentAlignment = Alignment.Center,
            ) { BottomSheetDefaults.DragHandle() }
        }
    }
}

/** How much of the screen the lines take, from the smallest stop to all of it. */
private val PANEL_SHARES = listOf(0.3f, 0.55f, 1f)

/** What is left to do, which leads to the next line on a tap, and the button to apply the receipt. */
@Composable
private fun StatusBar(
    status: ReviewStatus,
    ready: Boolean,
    onNext: (String) -> Unit,
    onDone: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (text, color) =
        when (status) {
            is ReviewStatus.NothingFound -> stringResource(Res.string.review_nothing) to colors.error
            is ReviewStatus.CheckAmounts -> stringResource(Res.string.review_check_amounts, status.count) to colors.error
            is ReviewStatus.TotalOnly -> stringResource(Res.string.review_total_only) to colors.onSurfaceVariant
            is ReviewStatus.Unassigned -> stringResource(Res.string.review_unassigned, status.count) to colors.tertiary
            is ReviewStatus.AllAssigned -> stringResource(Res.string.editor_remaining_done) to colors.primary
        }
    val jump = status.next?.let { Modifier.clickable(role = Role.Button) { onNext(it) } } ?: Modifier
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).then(jump))
            Button(onClick = onDone, enabled = ready) { Text(stringResource(Res.string.review_done)) }
        }
    }
}

@Composable
private fun Confirm(
    title: String,
    text: String?,
    confirm: String,
    onConfirm: () -> Unit,
    dismiss: String = stringResource(Res.string.action_cancel),
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = text?.let { { Text(it) } },
    confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss) } },
)
