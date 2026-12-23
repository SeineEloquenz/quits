package nz.eloque.quits.ui.components

import androidx.compose.runtime.Composable

/** Launchers for a receipt photo from the camera or the gallery. */
class ReceiptImagePicker(
    val takePhoto: () -> Unit,
    val pickImage: () -> Unit,
)

/**
 * Hands [onImage] a loader for an upright JPEG of the chosen photo, which gives null when it can't be read. Null where
 * the platform has no receipt scanning.
 */
@Composable
expect fun rememberReceiptImagePicker(onImage: (load: suspend () -> ByteArray?) -> Unit): ReceiptImagePicker?
