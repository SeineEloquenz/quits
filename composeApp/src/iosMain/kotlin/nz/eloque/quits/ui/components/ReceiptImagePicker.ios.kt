package nz.eloque.quits.ui.components

import androidx.compose.runtime.Composable

@Composable
actual fun rememberReceiptImagePicker(onImage: (load: suspend () -> ByteArray?) -> Unit): ReceiptImagePicker? = null
