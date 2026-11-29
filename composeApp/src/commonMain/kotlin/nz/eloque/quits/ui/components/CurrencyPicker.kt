package nz.eloque.quits.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.search_currency
import org.jetbrains.compose.resources.stringResource

internal fun currencyLabel(currency: Currency): String = "${currency.code} — ${Currencies.displayName(currency)}"

/** The [ListPickerRow]-styled currency picker (searchable ISO-4217 catalog), for use in a [ListFieldCard]. */
@Composable
fun CurrencyPickerRow(
    icon: ImageVector,
    fieldLabel: String,
    selected: Currency,
    onSelected: (Currency) -> Unit,
    modifier: Modifier = Modifier,
) {
    SearchablePickerRow(
        icon = icon,
        label = fieldLabel,
        selected = selected,
        selectedLabel = ::currencyLabel,
        onSelected = onSelected,
        search = { Currencies.search(it) },
        itemKey = { it.code },
        itemLabel = ::currencyLabel,
        searchLabel = stringResource(Res.string.search_currency),
        modifier = modifier,
    )
}

/** The searchable currency catalog as a bottom sheet. */
@Composable
fun CurrencyPickerSheet(
    onDismiss: () -> Unit,
    onSelected: (Currency) -> Unit,
) {
    SearchablePickerSheet(
        onDismiss = onDismiss,
        onSelected = onSelected,
        search = { Currencies.search(it) },
        itemKey = { it.code },
        itemLabel = ::currencyLabel,
        searchLabel = stringResource(Res.string.search_currency),
    )
}
