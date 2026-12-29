package app.covelit

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/** 1:1 round crop for your profile picture: drag to move, pinch to zoom, then about 400 x 400 goes up with uploadProfilePhoto. */
class CropActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var crop: CropView
    private lateinit var use: TextView
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data ?: run { finish(); return }
        val d = resources.displayMetrics.density
        crop = CropView(this)
        val hint = TextView(this).apply {
            text = "Drag and pinch to fit your face in the circle"
            setTextColor(getColor(R.color.text_muted))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, (14 * d).toInt(), 0, 0)
        }
        val cancel = TextView(this, null, 0, R.style.Covelit_Button).apply { text = "Cancel"; setOnClickListener { finish() } }
        use = TextView(this, null, 0, R.style.Covelit_Button_Primary).apply { text = "Use photo"; tag = "accent"; setOnClickListener { upload() } }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
            addView(cancel, LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f))
            addView(use, LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f).apply { marginStart = (10 * d).toInt() })
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(hint)
            addView(crop, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar)
        }
        setContentView(FrameLayout(this).apply { addView(root) })
        CovelitTheme.of(Store(this).theme).apply(this, root)

        scope.launch {
            val bmp = withContext(Dispatchers.IO) { decode(this@CropActivity, uri) }
            if (bmp == null) { toast("Couldn't open that picture"); finish() } else crop.setImage(bmp)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun upload() {
        if (busy) return
        val out = crop.export(400) ?: return
        val store = Store(this)
        val me = store.employee ?: run { finish(); return }
        busy = true
        use.text = "Uploading…"
        scope.launch {
            try {
                val b64 = withContext(Dispatchers.Default) {
                    val bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
                    Base64.encodeToString(bytes, Base64.NO_WRAP)
                }
                val json = CovelitApi.session(store.teamUrl, store.token, "uploadProfilePhoto",
                    mapOf("data" to b64, "mimeType" to "image/jpeg"), json = true, timeoutMs = 90_000)
                val url = json.optString("dpUrl")
                if (url.isNotBlank()) {
                    Avatars.seed(this@CropActivity, me.employeeId, url, out)
                    store.employeeJson = org.json.JSONObject(store.employeeJson).put("dpUrl", url).toString()
                }
                Sync.refreshTeam(this@CropActivity)
                toast("Your picture is updated")
                setResult(RESULT_OK)
                finish()
            } catch (e: SignedOutException) {
                Session.signOut(this@CropActivity, e.wipe, e.message ?: "")
                finish()
            } catch (e: CovelitException) {
                toast(e.message ?: "Couldn't upload it")
            } catch (e: IOException) {
                toast("Can't reach Google. Check your internet and try again.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                toast("Couldn't upload it: ${e.message}")
            } finally {
                busy = false
                if (!isFinishing) use.text = "Use photo"
            }
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    companion object {
        /** Reads the picture upright and no bigger than 2048 px on its long side. */
        fun decode(context: Context, uri: Uri): Bitmap? = try {
            if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
                    val long = maxOf(info.size.width, info.size.height)
                    if (long > 2048) dec.setTargetSampleSize((long + 2047) / 2048)
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                var sample = 1
                while (maxOf(opts.outWidth, opts.outHeight) / sample > 2048) sample *= 2
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }
}

/** Shows the picture under a round window. One finger moves it, two fingers zoom it. It always covers the circle. */
class CropView(context: Context) : View(context) {
    private var bmp: Bitmap? = null
    private var scale = 1f
    private var minScale = 1f
    private var tx = 0f
    private var ty = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var activePointer = -1
    private val circle = RectF()
    private val shade = Paint().apply { color = Color.argb(170, 0, 0, 0) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 2f * resources.displayMetrics.density }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val hole = Path()

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val next = (scale * d.scaleFactor).coerceIn(minScale, minScale * 6f)
            val f = next / scale
            // Zoom around the fingers.
            tx = d.focusX - (d.focusX - tx) * f
            ty = d.focusY - (d.focusY - ty) * f
            scale = next
            clamp()
            invalidate()
            return true
        }
    })

    fun setImage(b: Bitmap) {
        bmp = b
        if (width > 0) fit()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val side = minOf(w, h) * 0.82f
        circle.set((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2)
        hole.reset()
        hole.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        hole.addOval(circle, Path.Direction.CCW)
        if (bmp != null) fit()
    }

    private fun fit() {
        val b = bmp ?: return
        minScale = maxOf(circle.width() / b.width, circle.height() / b.height)
        scale = minScale
        tx = circle.centerX() - b.width * scale / 2
        ty = circle.centerY() - b.height * scale / 2
    }

    private fun clamp() {
        val b = bmp ?: return
        val w = b.width * scale
        val h = b.height * scale
        tx = tx.coerceIn(circle.right - w, circle.left)
        ty = ty.coerceIn(circle.bottom - h, circle.top)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { activePointer = e.getPointerId(0); lastX = e.x; lastY = e.y; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_POINTER_UP -> {
                // Keep dragging with the finger that stays.
                val up = e.actionIndex
                if (e.getPointerId(up) == activePointer) {
                    val keep = if (up == 0) 1 else 0
                    activePointer = e.getPointerId(keep)
                    lastX = e.getX(keep); lastY = e.getY(keep)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(activePointer)
                if (i >= 0 && !scaler.isInProgress) {
                    tx += e.getX(i) - lastX
                    ty += e.getY(i) - lastY
                    clamp()
                    invalidate()
                }
                if (i >= 0) { lastX = e.getX(i); lastY = e.getY(i) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> activePointer = -1
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val b = bmp ?: return
        m.setScale(scale, scale)
        m.postTranslate(tx, ty)
        c.drawBitmap(b, m, paint)
        c.drawPath(hole, shade)
        c.drawOval(circle, ring)
    }

    /** The square under the circle, at [size] x [size]. */
    fun export(size: Int): Bitmap? {
        val b = bmp ?: return null
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val k = size / circle.width()
        val mm = Matrix().apply { setScale(scale * k, scale * k); postTranslate((tx - circle.left) * k, (ty - circle.top) * k) }
        Canvas(out).apply { drawColor(Color.BLACK); drawBitmap(b, mm, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        return out
    }
}
