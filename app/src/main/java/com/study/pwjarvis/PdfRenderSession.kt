package com.study.pwjarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.*

/** One open page at a time per descriptor, including scrubber and overview requests. */
class PdfRenderSession @JvmOverloads constructor(context: Context, private val id: String,
        private val showMarks: Boolean = true, private val source: String = id) {
    fun interface Opened { fun complete(error: Throwable?) }
    fun interface Rendered { fun complete(bitmap: Bitmap?, error: Throwable?) }
    private val app = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private var pdf: PdfRenderer? = null
    private val links = LruCache<Int, List<PdfContents.Link>>(24)

    fun interface Contents { fun complete(entries: List<PdfContents.Entry>?) }

    fun outline(result: Contents): Job = scope.launch {
        val entries = withContext(Dispatchers.IO) {
            try { PdfContents.read(app,source) }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { null }
            catch (e: OutOfMemoryError) { null }
            catch (e: StackOverflowError) { null }
        }
        withContext(Dispatchers.Main) { result.complete(entries) }
    }

    fun link(page: Int,x: Float,y: Float): PdfContents.Link? =
        links.get(page)?.firstOrNull { it.area.contains(x,y) }

    @Volatile var pageCount = 0
        private set
    private var closed = false
    private val budget = (Runtime.getRuntime().maxMemory()/7).coerceIn(6L shl 20, 48L shl 20).toInt()
    private val pages = object : LruCache<String, Bitmap>(budget) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
        // An evicted bitmap may still be drawn by the UI. Its final owner releases it.
    }

    fun open(result: Opened) {
        scope.launch {
            var fd: ParcelFileDescriptor? = null
            var error: Throwable? = null
            try {
                fd = PdfCovers.open(app, source)
                val opened = PdfRenderer(fd)
                pdf = opened
                fd = null // ownership moved to PdfRenderer
                pageCount = opened.pageCount
                if (pageCount < 1) throw IOException("Empty PDF")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e }
            catch (e: OutOfMemoryError) { error = e }
            finally { runCatching { fd?.close() } }
            withContext(Dispatchers.Main) { result.complete(error) }
        }
    }

    fun render(index: Int, width: Int, rotation: Int, crop: Boolean, spread: Boolean,
               result: Rendered): Job = scope.launch {
        val pair = spread && index + 1 < pageCount
        val key = "$index/$width/$rotation/$crop/$pair"
        var value = pages.get(key)
        var error: Throwable? = null
        if (value == null) {
            try {
                val document = pdf ?: throw IOException("Document closed")
                for (attempt in 0..2) {
                    ensureActive()
                    try {
                        val target = max(48, width shr attempt)
                        val first = draw(document, index, target, rotation, crop, pair)
                        ensureActive()
                        value = if (!pair) first else {
                            val second = draw(document, index + 1, target, rotation, crop, true)
                            val combined = Bitmap.createBitmap(first.width + second.width + 8,
                                max(first.height, second.height), Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(combined)
                            canvas.drawBitmap(first, 0f, (combined.height - first.height)/2f, null)
                            canvas.drawBitmap(second, first.width + 8f, (combined.height - second.height)/2f, null)
                            first.recycle()
                            second.recycle()
                            combined
                        }
                        break
                    } catch (failure: OutOfMemoryError) {
                        trim()
                        if (attempt == 2) throw failure
                    }
                }
                ensureActive()
                value?.let { if (it.allocationByteCount <= budget) pages.put(key, it) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e }
            catch (e: OutOfMemoryError) { error = e }
        }
        withContext(Dispatchers.Main) { result.complete(value, error) }
    }

    private fun draw(doc: PdfRenderer, index: Int, width: Int, rotation: Int, crop: Boolean, pair: Boolean): Bitmap =
        doc.openPage(index).use { page ->
            require(page.width > 0 && page.height > 0)
            val pixels = min(budget/5.0, 6000000.0) / (if (pair) 3 else 1)
            val scale = minOf(width.toDouble()/page.width, 3072.0/page.width, 4096.0/page.height,
                sqrt(pixels / page.width / page.height))
            val bitmap = Bitmap.createBitmap(max(1,(page.width*scale).roundToInt()),
                max(1,(page.height*scale).roundToInt()), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            if (android.os.Build.VERSION.SDK_INT >= 35 && showMarks && links.get(index) == null) {
                try { links.put(index, PdfContents.links(page,pageCount)) }
                catch (failure: Exception) { links.put(index, emptyList()) }
                catch (missing: LinkageError) { links.put(index, emptyList()) }
            }
            if (showMarks) PdfInk.overlay(app,id,index,bitmap)
            if (!crop && rotation == 0) return@use bitmap
            val w = bitmap.width
            val h = bitmap.height
            var left = 0
            var top = 0
            var right = w
            var bottom = h
            if (crop) {
                val row = IntArray(w)
                var x0 = w
                var x1 = -1
                var y0 = h
                var y1 = -1
                for (y in 0 until h) {
                    bitmap.getPixels(row, 0, w, 0, y, w, 1)
                    for (x in 0 until w) {
                        val c = row[x]
                        if (Color.red(c) < 240 || Color.green(c) < 240 || Color.blue(c) < 240) {
                            x0 = min(x0, x)
                            x1 = max(x1, x)
                            y0 = min(y0, y)
                            y1 = max(y1, y)
                        }
                    }
                }
                if (x1 > x0 && y1 > y0) {
                    val pad = max(4, w / 100)
                    left = max(0, x0 - pad)
                    top = max(0, y0 - pad)
                    right = min(w, x1 + pad + 1)
                    bottom = min(h, y1 + pad + 1)
                }
            }
            val turn = Matrix().apply { setRotate(rotation.toFloat()) }
            val out = Bitmap.createBitmap(bitmap, left, top, right-left, bottom-top, turn, true)
            if (out !== bitmap) bitmap.recycle()
            out
        }

    fun refreshMarks(done: Runnable) {
        scope.launch {
            trim()
            withContext(Dispatchers.Main) { done.run() }
        }
    }

    fun trim() { pages.evictAll(); links.evictAll() }

    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        // The same executor closes the descriptor AFTER any non-interruptible render.
        worker.executor.execute {
            trim()
            runCatching { pdf?.close() }
            pdf = null
        }
        worker.close()
    }
}
