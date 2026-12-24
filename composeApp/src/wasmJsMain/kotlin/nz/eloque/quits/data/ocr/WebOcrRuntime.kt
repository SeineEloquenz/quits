package nz.eloque.quits.data.ocr

import kotlinx.coroutines.await
import org.khronos.webgl.Float32Array
import org.khronos.webgl.get
import org.khronos.webgl.set
import kotlin.js.Promise

/** Runs the models served next to the app on onnxruntime-web, served under `ort/`, in a worker so the page stays responsive. */
class WebOcrRuntime : OcrRuntime {
    private var ort: JsAny? = null

    override suspend fun model(name: String): OcrModel {
        val runtime = ort ?: importOrt().await<JsAny>().also { ort = it }
        val session = createSession(runtime, "$OCR_MODELS/$name").await<JsAny>()
        return object : OcrModel {
            override suspend fun run(input: OcrTensor): OcrTensor {
                val data = Float32Array(input.data.size)
                input.data.forEachIndexed { i, v -> data[i] = v }
                val (n, c, h, w) = input.shape.toList()
                val output = runSession(runtime, session, data, n, c, h, w).await<JsAny>()
                val values = outputData(output)
                return OcrTensor(
                    FloatArray(values.length) { values[it] },
                    IntArray(outputRank(output)) { outputDim(output, it) },
                )
            }

            override fun close() = releaseSession(session)
        }
    }

    override suspend fun dictionary(): List<String> =
        fetchText("$OCR_MODELS/dict.txt").await<JsString>().toString().lines().dropLastWhile {
            it.isEmpty()
        }
}

private fun importOrt(): Promise<JsAny> =
    js(
        """import(/* webpackIgnore: true */ new URL('ort/ort.wasm.min.mjs', document.baseURI).href).then(function (ort) {
        ort.env.wasm.proxy = true;
        ort.env.wasm.numThreads = self.crossOriginIsolated ? Math.min(4, navigator.hardwareConcurrency || 1) : 1;
        ort.env.wasm.wasmPaths = new URL('ort/', document.baseURI).href;
        return ort;
    })""",
    )

private fun createSession(
    ort: JsAny,
    url: String,
): Promise<JsAny> = js("ort.InferenceSession.create(url)")

private fun runSession(
    ort: JsAny,
    session: JsAny,
    data: Float32Array,
    n: Int,
    c: Int,
    h: Int,
    w: Int,
): Promise<JsAny> =
    js(
        """(function () {
        var feeds = {};
        feeds[session.inputNames[0]] = new ort.Tensor('float32', data, [n, c, h, w]);
        return session.run(feeds).then(function (r) { return r[session.outputNames[0]]; });
    })()""",
    )

private fun outputData(tensor: JsAny): Float32Array = js("tensor.data")

private fun outputRank(tensor: JsAny): Int = js("tensor.dims.length")

private fun outputDim(
    tensor: JsAny,
    index: Int,
): Int = js("tensor.dims[index]")

private fun releaseSession(session: JsAny) {
    js("session.release()")
}

private fun fetchText(url: String): Promise<JsString> =
    js("fetch(url).then(function (r) { if (!r.ok) throw new Error(url + ': ' + r.status); return r.text(); })")
