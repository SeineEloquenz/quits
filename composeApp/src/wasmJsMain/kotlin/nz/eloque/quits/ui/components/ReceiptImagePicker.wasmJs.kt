package nz.eloque.quits.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import nz.eloque.quits.domain.receipt.RECEIPT_MAX_PIXELS
import org.khronos.webgl.Int8Array
import org.khronos.webgl.get
import kotlin.js.Promise

@Composable
actual fun rememberReceiptImagePicker(onImage: (load: suspend () -> ByteArray?) -> Unit): ReceiptImagePicker? {
    val current by rememberUpdatedState(onImage)
    val scope = rememberCoroutineScope()
    return remember {
        fun pick(camera: Boolean) {
            scope.launch {
                val bytes = uprightJpeg(camera, RECEIPT_MAX_PIXELS).await<Int8Array?>() ?: return@launch
                current { if (bytes.length == 0) null else ByteArray(bytes.length) { bytes[it] } }
            }
        }
        ReceiptImagePicker(takePhoto = { pick(true) }, pickImage = { pick(false) })
    }
}

/** Asks for an image file, resolving to it as a JPEG with EXIF rotation applied and at most [maxPixels] pixels. Null when cancelled, empty when unreadable. */
private fun uprightJpeg(
    camera: Boolean,
    maxPixels: Int,
): Promise<Int8Array?> =
    js(
        """new Promise(function (resolve) {
        var input = document.createElement('input');
        input.type = 'file';
        input.accept = 'image/*';
        if (camera) input.capture = 'environment';
        input.oncancel = function () { resolve(null); };
        input.onchange = function () {
            var file = input.files[0];
            if (!file) { resolve(null); return; }
            createImageBitmap(file, { imageOrientation: 'from-image' }).then(function (bitmap) {
                var scale = Math.min(1, Math.sqrt(maxPixels / (bitmap.width * bitmap.height)));
                var canvas = document.createElement('canvas');
                canvas.width = Math.round(bitmap.width * scale);
                canvas.height = Math.round(bitmap.height * scale);
                canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height);
                canvas.toBlob(function (blob) {
                    if (!blob) { resolve(new Int8Array(0)); return; }
                    blob.arrayBuffer().then(function (buffer) { resolve(new Int8Array(buffer)); });
                }, 'image/jpeg', 0.9);
            }).catch(function () { resolve(new Int8Array(0)); });
        };
        input.click();
    })""",
    )
