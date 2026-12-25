package nl.giejay.android.tv.immich.plus

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.KeyEvent
import android.webkit.WebView

/**
 * Full-screen map of where a photo was taken, with layers and place filters. The map itself
 * (assets/photomap/map.html, Leaflet) handles the remote; this only forwards the buttons.
 */
@SuppressLint("SetJavaScriptEnabled")
fun showPhotoMap(context: Context, latitude: Double, longitude: Double) {
    fun asset(name: String) = context.assets.open("photomap/$name").bufferedReader().use { it.readText() }
    val page = asset("map.html")
        .replace("/*LEAFLET_CSS*/", asset("leaflet.css"))
        .replace("/*LEAFLET_JS*/", asset("leaflet.js"))
        .replace("/*LAT*/0", latitude.toString())
        .replace("/*LON*/0", longitude.toString())

    val web = WebView(context).apply {
        settings.javaScriptEnabled = true
        isFocusable = false
        setBackgroundColor(Color.BLACK)
        // An https base gives tile and place servers a normal origin and referrer.
        loadDataWithBaseURL("https://photomap.localhost/", page, "text/html", "utf-8", null)
    }

    Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
        setContentView(web)
        setOnKeyListener { _, code, event ->
            val key = when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> "up"
                KeyEvent.KEYCODE_DPAD_DOWN -> "down"
                KeyEvent.KEYCODE_DPAD_LEFT -> "left"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> "ok"
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "zoomin"
                KeyEvent.KEYCODE_MEDIA_REWIND -> "zoomout"
                KeyEvent.KEYCODE_MENU -> "menu"
                KeyEvent.KEYCODE_BACK -> "back"
                else -> return@setOnKeyListener false
            }
            if (key == "back") {
                // The page first closes its menu or details; only then does the map close.
                if (event.action == KeyEvent.ACTION_UP) {
                    web.evaluateJavascript("onKey('back')") { if (it != "true") dismiss() }
                }
            } else if (event.action == KeyEvent.ACTION_DOWN &&
                (event.repeatCount == 0 || (key != "ok" && key != "menu"))
            ) {
                web.evaluateJavascript("onKey('$key')", null)
            }
            true
        }
        setOnDismissListener { web.destroy() }
        show()
    }
}
