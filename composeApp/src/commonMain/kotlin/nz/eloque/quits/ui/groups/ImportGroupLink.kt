package nz.eloque.quits.ui.groups

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.add_group_import_link
import nz.eloque.quits.ui.components.rememberTextFilePicker
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Picks a group export, shows why it failed and reviews it before importing. */
@Composable
fun ImportGroupLink(
    modifier: Modifier = Modifier,
    viewModel: GroupsViewModel = koinViewModel(),
) {
    val importError by viewModel.importError.collectAsState()
    val importReview by viewModel.importReview.collectAsState()

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val pickFile = rememberTextFilePicker(IMPORT_MIME_TYPES, viewModel::importFile)
        TextButton(onClick = pickFile) {
            Text(stringResource(Res.string.add_group_import_link))
        }
        importError?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
    }

    importReview?.let { review ->
        ImportReviewDialog(
            review = review,
            onChooseFormat = viewModel::chooseImportFormat,
            onChooseCurrency = viewModel::chooseImportCurrency,
            onConfirm = viewModel::confirmImport,
            onDismiss = viewModel::dismissImport,
        )
    }
}

private val IMPORT_MIME_TYPES = listOf("application/json", "text/csv", "text/comma-separated-values", "text/plain")
