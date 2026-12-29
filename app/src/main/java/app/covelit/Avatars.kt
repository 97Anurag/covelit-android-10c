package app.covelit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.LruCache
import android.view.View
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Profile pictures: a disk cache keyed by employee ID + picture URL, a memory cache, and initials when there is none. */
object Avatars {
    private val memory = LruCache<String, Bitmap>(48)
    private val pool by lazy { Executors.newFixedThreadPool(3) }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private const val MAX_BYTES = 3 * 1024 * 1024

    private fun dir(context: Context) = File(context.cacheDir, "avatars").apply { mkdirs() }

    private fun key(id: String, url: String): String {
        val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)
        return safeId(id) + "_" + hash
    }

    private fun safeId(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)

    /** Matches only this person's cached files: <id>_<12 hex>(.png). */
    private fun mine(id: String, name: String) = Regex("^" + Regex.escape(safeId(id)) + "_[0-9a-f]{12}(\\.png)?$").matches(name)

    fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(2).uppercase()
            else -> (words.first().take(1) + words.last().take(1)).uppercase()
        }
    }

    /** Cached picture, or a download (call off the main thread). null = no picture: show initials. */
    fun loadBlocking(context: Context, id: String, url: String, size: Int): Bitmap? {
        if (id.isBlank() || !url.startsWith("https://")) return null
        val k = key(id, url)
        memory.get(k)?.let { return it }
        val file = File(dir(context), "$k.png")
        val raw = if (file.exists()) BitmapFactory.decodeFile(file.path) else download(url)?.also { bmp ->
            // Older pictures of this person go when the URL changes.
            dir(context).listFiles()?.filter { mine(id, it.name) }?.forEach { it.delete() }
            try { file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } } catch (_: Exception) { }
        }
        // One cached size for every place (top bar, drawer, notification), drawn scaled.
        val round = raw?.let { circle(it, maxOf(size, 256)) } ?: return null
        memory.put(k, round)
        return round
    }

    private fun download(url: String): Bitmap? = try {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000
            readTimeout = 8000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) null
            else {
                val bytes = conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) return null
                    }
                    out.toByteArray()
                }
                val square = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                square?.let { if (it.width > 400 || it.height > 400) centerSquare(it, 400) else centerSquare(it, minOf(it.width, it.height)) }
            }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    private fun centerSquare(src: Bitmap, out: Int): Bitmap {
        val side = minOf(src.width, src.height)
        val crop = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        return if (side == out) crop else Bitmap.createScaledBitmap(crop, out, out, true)
    }

    fun circle(src: Bitmap, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val sq = centerSquare(src, size)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(sq, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(out).drawOval(RectF(0f, 0f, size.toFloat(), size.toFloat()), p)
        return out
    }

    fun initialsBitmap(name: String, size: Int, tint: Int = 0xFFC8814A.toInt()): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawInitials(Canvas(out), RectF(0f, 0f, size.toFloat(), size.toFloat()), initials(name), tint)
        return out
    }

    internal fun drawInitials(c: Canvas, r: RectF, text: String, tint: Int) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(r.left, r.top, r.right, r.bottom, tint, darken(tint), Shader.TileMode.CLAMP)
        }
        c.drawOval(r, bg)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFF3E6.toInt()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = r.height() * 0.38f
        }
        c.drawText(text, r.centerX(), r.centerY() - (tp.descent() + tp.ascent()) / 2, tp)
    }

    private fun darken(c: Int): Int {
        val f = 0.55f
        return (c and 0xFF000000.toInt()) or ((((c shr 16) and 0xFF) * f).toInt() shl 16) or ((((c shr 8) and 0xFF) * f).toInt() shl 8) or (((c and 0xFF) * f).toInt())
    }

    /** A picture already in memory or on disk (no download), for drawing right now. null = not cached yet. */
    fun cached(context: Context, id: String, url: String, size: Int): Bitmap? {
        if (id.isBlank() || !url.startsWith("https://")) return null
        val k = key(id, url)
        memory.get(k)?.let { return it }
        val file = File(dir(context), "$k.png")
        if (!file.exists()) return null
        val round = BitmapFactory.decodeFile(file.path)?.let { circle(it, maxOf(size, 256)) } ?: return null
        memory.put(k, round)
        return round
    }

    /** Loads off the main thread and hands the picture back on it. */
    fun loadAsync(context: Context, id: String, url: String, size: Int, done: (Bitmap?) -> Unit) {
        if (id.isBlank() || !url.startsWith("https://")) { done(null); return }
        memory.get(key(id, url))?.let { done(it); return }
        val app = context.applicationContext
        pool.execute {
            val b = loadBlocking(app, id, url, size)
            main.post { done(b) }
        }
    }

    /** Your own new picture: put it in the cache under its new URL, so it shows at once with no download. */
    fun seed(context: Context, id: String, url: String, picture: Bitmap) {
        forget(context, id)
        val k = key(id, url)
        try { File(dir(context), "$k.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } } catch (_: Exception) { }
    }

    /** A new picture was uploaded: drop this person's cached ones. */
    fun forget(context: Context, id: String) {
        memory.snapshot().keys.filter { mine(id, it) }.forEach { memory.remove(it) }
        dir(context).listFiles()?.filter { mine(id, it.name) }?.forEach { it.delete() }
    }

    fun clearAll(context: Context) {
        memory.evictAll()
        dir(context).deleteRecursively()
    }
}

/** A round picture or initials, with an optional coloured ring (poke level or your status). */
class AvatarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var bitmap: Bitmap? = null
    private var text = "?"
    private var boundKey = ""
    var tint: Int = 0xFFC8814A.toInt()
        set(v) { field = v; invalidate() }
    var ringColor: Int = 0
        set(v) { field = v; invalidate() }
    var ringWidth: Float = 3f * resources.displayMetrics.density
        set(v) { field = v; invalidate() }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()

    fun bind(id: String, url: String, name: String) {
        text = Avatars.initials(name)
        contentDescription = name
        val key = "$id|$url"
        if (key == boundKey && bitmap != null) { invalidate(); return }
        boundKey = key
        bitmap = null
        invalidate()
        val size = maxOf(width, layoutParams?.width ?: 0, (96 * resources.displayMetrics.density).toInt())
        Avatars.loadAsync(context, id, url, size) { b -> if (boundKey == key) { bitmap = b; invalidate() } }
    }

    /** Shows a picture you just cropped, before the upload finishes. */
    fun showLocal(b: Bitmap) { bitmap = b; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val ring = if (ringColor != 0) ringWidth else 0f
        val gap = if (ringColor != 0) ringWidth * 0.8f else 0f
        val inset = ring + gap
        val r = RectF(inset, inset, width - inset, height - inset)
        val b = bitmap
        if (b != null) {
            val s = r.width() / b.width
            matrix.setScale(s, s)
            matrix.postTranslate(r.left, r.top)
            bmpPaint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(matrix) }
            canvas.drawOval(r, bmpPaint)
        } else {
            Avatars.drawInitials(canvas, r, text, tint)
        }
        if (ringColor != 0) {
            ringPaint.color = ringColor
            ringPaint.strokeWidth = ring
            canvas.drawOval(RectF(ring / 2, ring / 2, width - ring / 2, height - ring / 2), ringPaint)
        }
    }
}
