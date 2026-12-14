package com.auto.adbot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.TargetApi
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class BotService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val timer = Regex("""^0\d:\d\d$""")
    private var last = 0L
    private var idle = 0
    private var busy = false

    private val loop = object : Runnable {
        override fun run() {
            try { tick() } catch (e: Exception) {
                busy = false
                getSharedPreferences("cfg2", 0).edit().putString("dbg", "error: $e").apply()
            }
            h.postDelayed(this, 1500)
        }
    }

    override fun onServiceConnected() { h.post(loop) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { h.removeCallbacks(loop); super.onDestroy() }

    @TargetApi(30)
    private fun tick() {
        if (busy) return
        if (Build.VERSION.SDK_INT < 30) {
            getSharedPreferences("cfg2", 0).edit().putString("dbg", "يتطلب Android 11 أو أحدث").apply()
            return
        }
        busy = true
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(r: ScreenshotResult) {
                val b = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                r.hardwareBuffer.close()
                if (b == null) { busy = false; return }
                rec.process(InputImage.fromBitmap(b, 0))
                    .addOnSuccessListener { handle(it, b.width, b.height) }
                    .addOnCompleteListener { busy = false }
            }
            override fun onFailure(code: Int) {
                busy = false
                getSharedPreferences("cfg2", 0).edit().putString("dbg", "screenshot error $code").apply()
            }
        })
    }

    private fun handle(t: Text, w: Int, hh: Int) {
        val p = getSharedPreferences("cfg2", 0)
        val ls = t.textBlocks.flatMap { it.lines }
        p.edit().putString("dbg", "ocr ${w}x$hh\n" + ls.take(40).joinToString(" | ") { it.text }).apply()
        if (!p.getBoolean("on", false)) return
        if (System.currentTimeMillis() - last < 3000) return
        val txt = ls.map { it.text.trim().lowercase() }

        // شاشة الإعلان: انتظر العداد ثم اضغط X (بدون لمس زر "استمر")
        if (txt.any { it.contains("monetag") }) {
            if (txt.any { timer.matches(it) }) { idle = 0; return }
            if (++idle < 2) return
            idle = 0
            tap(w * 0.92f, hh * 0.185f)
            last = System.currentTimeMillis()
            return
        }
        idle = 0

        // داخل اللعبة: Claim أولًا ثم Open
        for (k in listOf("claim", "open")) {
            val ks = p.getString(k, k)!!.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val l = ls.firstOrNull { line ->
                val s = line.text.trim().lowercase()
                ks.any { s.startsWith(it) && s.length <= it.length + 2 } && line.boundingBox != null
            } ?: continue
            val b = l.boundingBox!!
            tap(b.exactCenterX(), b.exactCenterY())
            last = System.currentTimeMillis()
            return
        }
    }

    private fun tap(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT >= 24) {
            val path = Path().apply { moveTo(x, y) }
            dispatchGesture(
                GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 50)).build(),
                null, null
            )
        }
    }
}
