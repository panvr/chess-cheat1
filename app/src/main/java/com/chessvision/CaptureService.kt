package com.chessvision

import android.app.*
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.*
import android.os.*
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import org.opencv.android.OpenCVLoader

class CaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var projection: MediaProjection? = null
    private var overlay: View? = null
    private lateinit var engine: Engine

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || projection != null) return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("cv", "Capture", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "cv").setContentTitle("ChessVision is capturing")
            .setSmallIcon(android.R.drawable.ic_menu_view).build())
        if (!OpenCVLoader.initLocal()) { stopSelf(); return START_NOT_STICKY }
        engine = Engine(this)

        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>("data")!!
        val mp = getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(intent.getIntExtra("code", 0), data)!!
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, Handler(Looper.getMainLooper()))

        val m = resources.displayMetrics
        val reader = ImageReader.newInstance(m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 2)
        mp.createVirtualDisplay("cv", m.widthPixels, m.heightPixels, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null)

        var flipped = false
        var learn = false
        var previous: String? = null
        var shown: String? = null
        val text = TextView(this).apply { text = "Show the start position, tap Learn"; setTextColor(Color.WHITE) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xDD202020.toInt())
            setPadding(16, 16, 16, 16)
            addView(text)
        }
        fun button(label: String, action: (Button) -> Unit) = box.addView(Button(this).apply {
            this.text = label; setOnClickListener { action(this) }
        })
        button("Learn") { learn = true; shown = null }
        button("I play White") { flipped = !flipped; shown = null; it.text = if (flipped) "I play Black" else "I play White" }
        button("Close") { stopSelf() }

        val wm = getSystemService(WindowManager::class.java)
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
        var dx = 0f
        var dy = 0f
        text.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) { dx = lp.x - e.rawX; dy = lp.y - e.rawY }
            if (e.action == MotionEvent.ACTION_MOVE) {
                lp.x = (e.rawX + dx).toInt(); lp.y = (e.rawY + dy).toInt()
                wm.updateViewLayout(box, lp)
            }
            true
        }
        wm.addView(box, lp)
        overlay = box

        val vision = Vision()
        scope.launch {
            while (isActive) {
                delay(700)
                val image = reader.acquireLatestImage()
                // A still screen sends no new frames, so keep the last one
                if (image != null) {
                    val plane = image.planes[0]
                    val full = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
                    full.copyPixelsFromBuffer(plane.buffer)
                    image.close()
                    last = Bitmap.createBitmap(full, 0, 0, m.widthPixels, m.heightPixels)
                }
                val frame = last ?: continue
                val board = withContext(Dispatchers.Default) { vision.board(frame) }
                if (board == null) { text.text = "No board found"; continue }
                if (learn) {
                    learn = false
                    vision.learn(board)
                    text.text = if (vision.learned) "Pieces learned" else "Learn failed: need start position"
                }
                if (!vision.learned) continue
                val placement = vision.read(board, flipped) ?: continue
                // Require two matching reads so mid-animation frames are skipped
                if (placement == previous && placement != shown) {
                    shown = placement
                    val fen = "$placement ${if (flipped) "b" else "w"} - - 0 1"
                    text.text = "Thinking..."
                    text.text = withContext(Dispatchers.IO) { engine.analyze(fen) }
                }
                previous = placement
            }
        }
        return START_NOT_STICKY
    }

    private var last: Bitmap? = null

    override fun onDestroy() {
        scope.cancel()
        projection?.stop()
        overlay?.let { getSystemService(WindowManager::class.java).removeView(it) }
        if (::engine.isInitialized) engine.close()
        super.onDestroy()
    }
}
