package nl.giejay.android.tv.immich.plus

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Self-update from the home server: http://192.168.10.2:8088/version.json + the APK it names
 * (written by scripts/immichtv.sh release). The APK is signed with the same key, so it installs over this one.
 */
object PlusUpdater {
    private const val BASE = "http://192.168.10.2:8088"
    private val http = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    class Info(val code: Long, val name: String, val apk: String, val notes: String)

    fun current(f: Fragment): Pair<Long, String> = runCatching {
        val p = f.requireContext().packageManager.getPackageInfo(f.requireContext().packageName, 0)
        @Suppress("DEPRECATION") (p.versionCode.toLong() to (p.versionName ?: "?"))
    }.getOrDefault(0L to "?")

    suspend fun latest(): Info? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$BASE/version.json").build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val j = JSONObject(r.body?.string() ?: return@use null)
                Info(j.optLong("versionCode"), j.optString("versionName"), j.optString("apk"), j.optString("notes"))
            }
        }.getOrNull()
    }

    suspend fun download(f: Fragment, info: Info): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(f.requireContext().externalCacheDir ?: f.requireContext().cacheDir, "updates").apply { mkdirs() }
            val out = File(dir, "immich-tv.apk")
            http.newCall(Request.Builder().url("$BASE/${info.apk}").build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body?.byteStream()?.use { inp -> out.outputStream().use { inp.copyTo(it) } } ?: return@use null
                out
            }
        }.getOrNull()?.takeIf { it.length() > 1_000_000 }
    }

    fun install(f: Fragment, apk: File) {
        val ctx = f.requireContext()
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".plusfiles", apk)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        // Go straight to the system installer so Fire OS does not show an "Open with" chooser.
        runCatching {
            val cands = ctx.packageManager.queryIntentActivities(i, 0)
            (cands.firstOrNull { it.activityInfo.packageName == "com.android.packageinstaller" }
                ?: cands.firstOrNull { it.activityInfo.packageName.contains("packageinstaller") })
                ?.let { i.setPackage(it.activityInfo.packageName) }
        }
        runCatching { ctx.startActivity(i) }.onFailure {
            Toast.makeText(ctx, "Could not open the installer: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }
}

/** On start: quietly check, and only speak up when a newer version exists. */
fun Fragment.offerUpdateIfAny() = checkForUpdate(quiet = true)

fun Fragment.checkForUpdate(quiet: Boolean = false) {
    lifecycleScope.launch {
        val info = PlusUpdater.latest()
        if (!isAdded) return@launch
        val (code, name) = PlusUpdater.current(this@checkForUpdate)
        when {
            info == null -> if (!quiet) Toast.makeText(requireContext(), "Update server not reachable", Toast.LENGTH_LONG).show()
            info.code <= code -> if (!quiet) Toast.makeText(requireContext(), "You have the newest version ($name)", Toast.LENGTH_LONG).show()
            else -> AlertDialog.Builder(requireContext())
                .setTitle("Version ${info.name} is available")
                .setMessage(info.notes.ifBlank { "You have $name." })
                .setPositiveButton("Install") { _, _ -> downloadAndInstall(info) }
                .setNegativeButton("Later", null)
                .show()
        }
    }
}

private fun Fragment.downloadAndInstall(info: PlusUpdater.Info) {
    Toast.makeText(requireContext(), "Downloading ${info.name}…", Toast.LENGTH_LONG).show()
    lifecycleScope.launch {
        val apk = PlusUpdater.download(this@downloadAndInstall, info)
        if (!isAdded) return@launch
        if (apk == null) Toast.makeText(requireContext(), "Download failed", Toast.LENGTH_LONG).show()
        else PlusUpdater.install(this@downloadAndInstall, apk)
    }
}

/** "What's new": the bundled changelog (assets/changelog.txt), newest first. Up/Down scroll. */
fun Fragment.showChangelog() {
    val ctx = requireContext()
    val text = runCatching { ctx.assets.open("changelog.txt").bufferedReader().use { it.readText() } }.getOrDefault("No changelog.")
    val (_, name) = PlusUpdater.current(this)
    val scroll = ScrollView(ctx).apply {
        isFocusable = true
        setPadding(ctx.dp(24), ctx.dp(12), ctx.dp(24), ctx.dp(12))
        addView(TextView(ctx).apply {
            this.text = text
            textSize = 16f
            setTextColor(Color.parseColor("#E8EAED"))
            setLineSpacing(0f, 1.2f)
        })
    }
    AlertDialog.Builder(ctx, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
        .setTitle("What's new (installed: $name)")
        .setView(scroll)
        .setPositiveButton("Check for updates") { _, _ -> checkForUpdate() }
        .setNegativeButton("Close", null)
        .show()
    scroll.requestFocus()
}
