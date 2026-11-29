package nz.eloque.quits.ui.components

import androidx.compose.runtime.Composable

/** Launchers for a receipt photo from the camera or the gallery. */
class ReceiptImagePicker(
    val takePhoto: () -> Unit,
    val pickImage: () -> Unit,
)

/** Hands [onImage] an upright JPEG of the chosen photo. Null where the platform has no receipt scanning. */
@Composable
expect fun rememberReceiptImagePicker(onImage: (ByteArray) -> Unit): ReceiptImagePicker?
