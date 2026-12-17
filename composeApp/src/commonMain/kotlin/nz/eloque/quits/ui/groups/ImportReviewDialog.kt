package nz.eloque.quits.ui.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
import nz.eloque.quits.application.transfer.ImportPreview
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.action_cancel
import nz.eloque.quits.resources.add_group_import_failed
import nz.eloque.quits.resources.groups_base_currency
import nz.eloque.quits.resources.import_action
import nz.eloque.quits.resources.import_best_effort
import nz.eloque.quits.resources.import_currency_hint
import nz.eloque.quits.resources.import_entries
import nz.eloque.quits.resources.import_fetching_rates
import nz.eloque.quits.resources.import_format
import nz.eloque.quits.resources.import_issue_amount_rounded
import nz.eloque.quits.resources.import_issue_balance_mismatch
import nz.eloque.quits.resources.import_issue_historical_rates_filled
import nz.eloque.quits.resources.import_issue_payments_netted
import nz.eloque.quits.resources.import_issue_rate_filled
import nz.eloque.quits.resources.import_issue_rates_to_fetch
import nz.eloque.quits.resources.import_issue_skipped
import nz.eloque.quits.resources.import_issues_title
import nz.eloque.quits.resources.import_members
import nz.eloque.quits.resources.import_origin_entry
import nz.eloque.quits.resources.import_origin_line
import nz.eloque.quits.resources.import_origin_settlement
import nz.eloque.quits.resources.import_origin_titled
import nz.eloque.quits.resources.import_rates_failed
import nz.eloque.quits.resources.import_report_problem
import nz.eloque.quits.resources.import_review_summary
import nz.eloque.quits.resources.import_review_title
import nz.eloque.quits.resources.import_settlements
import nz.eloque.quits.resources.import_skip_invalid
import nz.eloque.quits.resources.import_skip_mixed_signs
import nz.eloque.quits.resources.import_skip_no_effect
import nz.eloque.quits.resources.import_skip_no_rate
import nz.eloque.quits.resources.import_skip_same_member
import nz.eloque.quits.resources.import_skip_unknown_member
import nz.eloque.quits.resources.import_skip_zero
import nz.eloque.quits.ui.about.ISSUES_URL
import nz.eloque.quits.ui.components.CurrencyPickerRow
import nz.eloque.quits.ui.components.ListFieldCard
import nz.eloque.quits.ui.components.display
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ImportReviewDialog(
    review: ImportReview,
    onChooseFormat: (GroupImporter) -> Unit,
    onChooseCurrency: (Currency) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val preview = review.preview
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.import_review_title, preview.format.displayName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (preview.alternatives.isNotEmpty()) {
                    Text(stringResource(Res.string.import_format), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (listOf(preview.format) + preview.alternatives).sortedBy { it.displayName }.forEach { format ->
                            FilterChip(
                                selected = format == preview.format,
                                onClick = { onChooseFormat(format) },
                                label = { Text(format.displayName) },
                            )
                        }
                    }
                }
                val currency = review.baseCurrency
                if (currency != null) {
                    Text(stringResource(Res.string.import_currency_hint), style = MaterialTheme.typography.bodyMedium)
                    ListFieldCard {
                        CurrencyPickerRow(
                            icon = Icons.Default.Payments,
                            fieldLabel = stringResource(Res.string.groups_base_currency),
                            selected = currency,
                            onSelected = onChooseCurrency,
                            codeOnly = true,
                        )
                    }
                }
                when (preview) {
                    is ImportPreview.Ready -> ReadySummary(preview)
                    is ImportPreview.Failed ->
                        Text(
                            stringResource(Res.string.add_group_import_failed, preview.reason),
                            color = MaterialTheme.colorScheme.error,
                        )
                    is ImportPreview.NeedsBaseCurrency -> Unit
                }
                if (review.fetchFailed) {
                    Text(stringResource(Res.string.import_rates_failed), color = MaterialTheme.colorScheme.error)
                }
                if (!preview.format.lossless) {
                    Column {
                        Text(
                            stringResource(Res.string.import_best_effort),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val uriHandler = LocalUriHandler.current
                        TextButton(onClick = { uriHandler.openUri(ISSUES_URL) }, contentPadding = PaddingValues(0.dp)) {
                            Text(stringResource(Res.string.import_report_problem))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = preview is ImportPreview.Ready && !review.fetching) {
                Text(stringResource(if (review.fetching) Res.string.import_fetching_rates else Res.string.import_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

@Composable
private fun ReadySummary(preview: ImportPreview.Ready) {
    val group = preview.group
    Text(
        stringResource(
            Res.string.import_review_summary,
            group.name,
            pluralStringResource(Res.plurals.import_members, group.members.size, group.members.size),
            pluralStringResource(Res.plurals.import_entries, group.entries.size, group.entries.size),
            pluralStringResource(Res.plurals.import_settlements, group.settlements.size, group.settlements.size),
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (preview.issues.isNotEmpty()) {
        Text(stringResource(Res.string.import_issues_title), style = MaterialTheme.typography.labelLarge)
        preview.issues.forEach { Text("• ${issueText(it)}", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun issueText(issue: ImportIssue): String =
    when (issue) {
        is ImportIssue.Skipped -> stringResource(Res.string.import_issue_skipped, originText(issue.at), reasonText(issue.reason))
        is ImportIssue.AmountRounded -> stringResource(Res.string.import_issue_amount_rounded, originText(issue.at))
        is ImportIssue.RatesToFetch -> stringResource(Res.string.import_issue_rates_to_fetch, issue.from.code, issue.to.code)
        is ImportIssue.RateFilled -> stringResource(Res.string.import_issue_rate_filled, issue.rate.label())
        is ImportIssue.HistoricalRatesFilled ->
            stringResource(
                Res.string.import_issue_historical_rates_filled,
                issue.from.code,
                issue.to.code,
            )
        is ImportIssue.PaymentsNetted -> stringResource(Res.string.import_issue_payments_netted, originText(issue.at))
        is ImportIssue.BalanceMismatch ->
            stringResource(Res.string.import_issue_balance_mismatch, issue.member, issue.expected.display(), issue.actual.display())
    }

@Composable
private fun originText(origin: ImportOrigin): String {
    val title = origin.title?.takeIf { it.isNotBlank() }
    return when {
        title != null -> stringResource(Res.string.import_origin_titled, title)
        origin.kind == ImportOrigin.Kind.ENTRY -> stringResource(Res.string.import_origin_entry, origin.index)
        origin.kind == ImportOrigin.Kind.SETTLEMENT -> stringResource(Res.string.import_origin_settlement, origin.index)
        else -> stringResource(Res.string.import_origin_line, origin.index)
    }
}

@Composable
private fun reasonText(reason: SkipReason): String =
    when (reason) {
        SkipReason.MixedSigns -> stringResource(Res.string.import_skip_mixed_signs)
        SkipReason.Zero -> stringResource(Res.string.import_skip_zero)
        SkipReason.NoEffect -> stringResource(Res.string.import_skip_no_effect)
        SkipReason.SameMember -> stringResource(Res.string.import_skip_same_member)
        SkipReason.UnknownMember -> stringResource(Res.string.import_skip_unknown_member)
        SkipReason.NoRate -> stringResource(Res.string.import_skip_no_rate)
        is SkipReason.Invalid -> stringResource(Res.string.import_skip_invalid)
    }
