package nl.giejay.android.tv.immich.plus

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import java.util.Locale

/** Full-screen Google Maps view of where a photo was taken. Up/Down zoom, OK toggles satellite, Back closes. */
@SuppressLint("SetJavaScriptEnabled")
fun showPhotoMap(context: Context, latitude: Double, longitude: Double) {
    val web = WebView(context).apply {
        settings.javaScriptEnabled = true
        isFocusable = false
        setBackgroundColor(Color.BLACK)
    }
    var zoom = 15
    var satellite = false
    fun load() {
        val url = String.format(
            Locale.US, "https://maps.google.com/maps?q=%.6f,%.6f&z=%d&t=%s&output=embed",
            latitude, longitude, zoom, if (satellite) "k" else "m"
        )
        // The keyless embed only works inside an iframe.
        web.loadDataWithBaseURL(
            "https://localhost/",
            "<body style='margin:0'><iframe src='$url' style='border:0;width:100vw;height:100vh'></iframe></body>",
            "text/html", "utf-8", null
        )
    }

    val hint = TextView(context).apply {
        text = "▲▼ Zoom  ·  OK Satellite  ·  Back Close"
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#B3000000"))
        setPadding(24, 12, 24, 12)
    }
    val root = FrameLayout(context).apply {
        addView(web)
        addView(hint, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ))
    }

    Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
        setContentView(root)
        setOnKeyListener { _, key, event ->
            val press = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
            when (key) {
                KeyEvent.KEYCODE_DPAD_UP -> if (press && zoom < 20) { zoom += 2; load() }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (press && zoom > 3) { zoom -= 2; load() }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (press) { satellite = !satellite; load() }
                else -> return@setOnKeyListener false
            }
            true
        }
        setOnDismissListener {
            root.removeView(web)
            web.destroy()
        }
        load()
        show()
    }
}
