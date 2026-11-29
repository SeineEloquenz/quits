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

/** Largest receipt photo in pixels, capped by area so tall receipts keep readable text. */
const val RECEIPT_MAX_PIXELS = 4_000_000
