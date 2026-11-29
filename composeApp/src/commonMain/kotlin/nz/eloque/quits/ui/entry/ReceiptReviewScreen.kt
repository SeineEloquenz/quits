package nz.eloque.quits.ui.entry

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.action_cancel
import nz.eloque.quits.resources.editor_item_label
import nz.eloque.quits.resources.editor_placeholder_amount
import nz.eloque.quits.resources.editor_remove_item
import nz.eloque.quits.resources.review_discard
import nz.eloque.quits.resources.review_discard_title
import nz.eloque.quits.resources.review_fees
import nz.eloque.quits.resources.review_fees_hint
import nz.eloque.quits.resources.review_itemize
import nz.eloque.quits.resources.review_items
import nz.eloque.quits.resources.review_matches
import nz.eloque.quits.resources.review_nothing
import nz.eloque.quits.resources.review_off_by
import nz.eloque.quits.resources.review_replace
import nz.eloque.quits.resources.review_replace_message
import nz.eloque.quits.resources.review_replace_title
import nz.eloque.quits.resources.review_title
import nz.eloque.quits.resources.review_total
import nz.eloque.quits.resources.review_use_total
import nz.eloque.quits.ui.components.display
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

/** Shows a scanned receipt next to its editable lines, then applies it as the total or as itemized lines. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptReviewScreen(
    review: ReceiptReview,
    currency: Currency,
    replacesItems: Boolean,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
    onUseTotal: () -> Unit,
    onItemize: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmReplace by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { confirmDiscard = true })
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints {
            val photoHeight = min(320.dp, maxHeight * 0.4f)
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                TopAppBar(
                    title = { Text(stringResource(Res.string.review_title)) },
                    navigationIcon = {
                        IconButton(onClick = { confirmDiscard = true }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.action_cancel))
                        }
                    },
                )
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    ReceiptPhoto(review.image, photoHeight)
                    val (fees, items) = review.lines.partition { it.fee }
                    if (review.lines.isEmpty() && review.total.isBlank()) {
                        Text(stringResource(Res.string.review_nothing), Modifier.padding(vertical = 16.dp))
                    }
                    if (items.isNotEmpty()) SectionTitle(stringResource(Res.string.review_items))
                    items.forEach { line -> LineRow(line, onChange) }
                    if (fees.isNotEmpty()) {
                        SectionTitle(stringResource(Res.string.review_fees))
                        Text(
                            stringResource(Res.string.review_fees_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    fees.forEach { line -> LineRow(line, onChange) }
                    SectionTitle(stringResource(Res.string.review_total))
                    AmountField(review.total, { value -> onChange { it.copy(total = value) } }, Modifier.fillMaxWidth())
                    review.difference(currency)?.takeIf { review.lines.isNotEmpty() }?.let { difference ->
                        Text(
                            if (difference.isZero) {
                                stringResource(Res.string.review_matches)
                            } else {
                                stringResource(Res.string.review_off_by, difference.display())
                            },
                            color = if (difference.isZero) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onUseTotal,
                        enabled = review.total.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(Res.string.review_use_total)) }
                    Button(
                        onClick = { if (replacesItems) confirmReplace = true else onItemize() },
                        enabled = review.lines.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(Res.string.review_itemize)) }
                }
            }
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(Res.string.review_discard_title)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.review_discard)) } },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(Res.string.action_cancel)) }
            },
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
                    onItemize()
                }) { Text(stringResource(Res.string.review_replace)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplace = false }) { Text(stringResource(Res.string.action_cancel)) }
            },
        )
    }
}

/** The whole receipt photo in a compact box, shown at full width when tapped. */
@Composable
private fun ReceiptPhoto(
    image: ByteArray,
    height: Dp,
) {
    val bitmap = remember(image) { runCatching { image.decodeToImageBitmap() }.getOrNull() } ?: return
    var expanded by remember { mutableStateOf(false) }
    Image(
        bitmap,
        contentDescription = null,
        contentScale = if (expanded) ContentScale.FillWidth else ContentScale.Fit,
        alignment = Alignment.TopCenter,
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (expanded) Modifier else Modifier.height(height))
                .clip(MaterialTheme.shapes.medium)
                .clickable { expanded = !expanded },
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun LineRow(
    line: ReviewLine,
    onChange: ((ReceiptReview) -> ReceiptReview) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = line.label,
            onValueChange = { value -> onChange { it.withLine(line.id) { l -> l.copy(label = value) } } },
            placeholder = { Text(stringResource(Res.string.editor_item_label)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        AmountField(
            line.amount,
            { value -> onChange { it.withLine(line.id) { l -> l.copy(amount = value) } } },
            Modifier.width(120.dp),
        )
        IconButton(onClick = { onChange { it.withoutLine(line.id) } }) {
            Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.editor_remove_item))
        }
    }
}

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
