package nz.eloque.quits.ui.components

import androidx.compose.runtime.Composable

/** Returns a launcher that lets the user pick a file of one of [mimeTypes] and hands its name and text to [onPicked]. Cancelling does nothing. */
@Composable
expect fun rememberTextFilePicker(
    mimeTypes: List<String>,
    onPicked: (name: String?, text: String) -> Unit,
): () -> Unit
