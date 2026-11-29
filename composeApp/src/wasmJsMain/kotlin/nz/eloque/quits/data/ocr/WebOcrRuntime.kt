package nz.eloque.quits.data.ocr

import kotlinx.coroutines.await
import org.khronos.webgl.Float32Array
import org.khronos.webgl.get
import org.khronos.webgl.set
import kotlin.js.Promise

/** Runs the models served under `ocr/` on onnxruntime-web, served under `ort/`, kept in their own browser cache. */
class WebOcrRuntime : OcrRuntime {
    private var ort: JsAny? = null
    private val files = OCR_MODELS + OCR_ENGINE

    override val source get() = locationHost()
    override val totalBytes = files.sumOf { it.bytes }

    override suspend fun missingBytes() = files.filterNot { isCached(it.path).await<JsBoolean>().toBoolean() }.sumOf { it.bytes }

    override suspend fun download(progress: (Float) -> Unit) {
        val missing = files.filterNot { isCached(it.path).await<JsBoolean>().toBoolean() }
        val total = missing.sumOf { it.bytes }.coerceAtLeast(1)
        var done = 0L
        missing.forEach {
            cache(it.path).await<JsAny?>()
            done += it.bytes
            progress(done.toFloat() / total)
        }
    }

    override suspend fun remove() {
        dropCache().await<JsAny?>()
    }

    override suspend fun model(name: String): OcrModel {
        val runtime = ort ?: importOrt().await<JsAny>().also { ort = it }
        val session = createSession(runtime, "ocr/$name").await<JsAny>()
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
        fetchText("ocr/ppocrv5_dict.txt").await<JsString>().toString().lines().dropLastWhile {
            it.isEmpty()
        }
}

private fun importOrt(): Promise<JsAny> =
    js(
        """import(/* webpackIgnore: true */ new URL('ort/ort.wasm.min.mjs', document.baseURI).href).then(function (ort) {
        ort.env.wasm.numThreads = 1;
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

private fun locationHost(): String = js("window.location.host")

// Must match OCR_CACHE in sw.js, which serves these files from this cache.
private fun isCached(path: String): Promise<JsBoolean> =
    js(
        """(typeof caches === 'undefined') ? Promise.resolve(true) : caches.open('quits-ocr')
        .then(function (c) { return c.match(new URL(path, document.baseURI).href); })
        .then(function (r) { return !!r; })""",
    )

private fun cache(path: String): Promise<JsAny?> =
    js("caches.open('quits-ocr').then(function (c) { return c.add(new URL(path, document.baseURI).href); })")

private fun dropCache(): Promise<JsAny?> = js("(typeof caches === 'undefined') ? Promise.resolve(false) : caches.delete('quits-ocr')")
