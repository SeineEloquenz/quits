package nz.eloque.quits.ui.components

import androidx.compose.runtime.Composable

/** A launcher for picking a file of one of [mimeTypes], whose name and text go to [onPicked]. */
@Composable
expect fun rememberTextFilePicker(
    mimeTypes: List<String>,
    onPicked: (name: String?, text: String) -> Unit,
): () -> Unit
