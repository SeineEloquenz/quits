package nz.eloque.quits.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

@Composable
actual fun rememberReceiptImagePicker(onImage: (ByteArray) -> Unit): ReceiptImagePicker? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnImage by rememberUpdatedState(onImage)
    val photo = remember { File(context.cacheDir, "receipts/photo.jpg").apply { parentFile?.mkdirs() } }
    // Must match the FileProvider authority in the app manifest.
    val photoUri = remember { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photo) }

    fun load(uri: Uri) {
        scope.launch {
            val image = withContext(Dispatchers.IO) { runCatching { uprightJpeg(context, uri) }.getOrNull() }
            photo.delete()
            image?.let(currentOnImage)
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) load(photoUri) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::load) }
    return remember {
        ReceiptImagePicker(
            takePhoto = { camera.launch(photoUri) },
            pickImage = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        )
    }
}

/** Decodes with EXIF rotation applied, scaled to at most [MAX_SIDE] pixels on the long side. */
private fun uprightJpeg(
    context: Context,
    uri: Uri,
): ByteArray {
    val bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longSide = maxOf(info.size.width, info.size.height)
            if (longSide > MAX_SIDE) {
                val scale = MAX_SIDE.toFloat() / longSide
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
        }
    return ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bitmap.recycle()
        out.toByteArray()
    }
}

private const val MAX_SIDE = 2000
