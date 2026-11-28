package nl.giejay.android.tv.immich.plus

import android.app.AlertDialog
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.github.alexzhirkevich.customqrgenerator.QrData
import com.github.alexzhirkevich.customqrgenerator.vector.QrCodeDrawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.android.tv.immich.R
import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.android.tv.immich.shared.prefs.MetaDataScreen
import nl.giejay.android.tv.immich.shared.prefs.PreferenceManager
import nl.giejay.android.tv.immich.shared.prefs.SCREENSAVER_ANIMATE_ASSET_SLIDE
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_ANIMATION_SPEED
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_DPAD_SEEK_IN_VIDEO
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_FORCE_ORIGINAL_VIDEO
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_GLIDE_TRANSFORMATION
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_INTERVAL
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_MAX_CUT_OFF_HEIGHT
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_MAX_CUT_OFF_WIDTH
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_ONLY_USE_THUMBNAILS
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_PAN_EFFECT
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_SHOW_DATE_TOP_LEFT
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_ZOOM_EFFECT
import nl.giejay.android.tv.immich.shared.prefs.SLIDER_ZOOM_SCROLL_PANORAMAS
import nl.giejay.android.tv.immich.shared.util.toSliderItems
import nl.giejay.android.tv.immich.slider.ImmichMediaSliderArgs
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.model.MetaDataType
import nl.giejay.mediaslider.viewmodel.MediaSliderViewModel

/** Opens [assets] in the photo viewer at [index]. [story] = memory mode: progress bar and autoplay. */
fun Fragment.openPlusSlider(assets: List<Asset>, index: Int, story: Boolean = false) {
    if (assets.isEmpty()) return
    val items = assets.toSliderItems(keepOrder = true, mergePortrait = false)
    val start = items.indexOfFirst { it.ids().contains(assets[index.coerceIn(assets.indices)].id) }.coerceAtLeast(0)
    val config = MediaSliderConfiguration(
        start,
        PreferenceManager.get(SLIDER_INTERVAL),
        PreferenceManager.get(SLIDER_ONLY_USE_THUMBNAILS),
        isVideoSoundEnable = true,
        items,
        null,
        animationSpeedMillis = PreferenceManager.get(SLIDER_ANIMATION_SPEED),
        maxCutOffHeight = PreferenceManager.get(SLIDER_MAX_CUT_OFF_HEIGHT),
        maxCutOffWidth = PreferenceManager.get(SLIDER_MAX_CUT_OFF_WIDTH),
        glideTransformation = PreferenceManager.get(SLIDER_GLIDE_TRANSFORMATION),
        enableSlideAnimation = PreferenceManager.get(SCREENSAVER_ANIMATE_ASSET_SLIDE),
        gradiantOverlay = false,
        metaDataConfig = PreferenceManager.getAllMetaData(MetaDataScreen.VIEWER)
            .filter { story || it.type != MetaDataType.MEDIA_COUNT },
        zoomAndScrollPanorama = PreferenceManager.get(SLIDER_ZOOM_SCROLL_PANORAMAS),
        zoomEffectPercent = PreferenceManager.get(SLIDER_ZOOM_EFFECT),
        panEffectPercent = PreferenceManager.get(SLIDER_PAN_EFFECT),
        useLargeVideoBuffer = PreferenceManager.get(SLIDER_FORCE_ORIGINAL_VIDEO),
        dpadSeeksInVideo = PreferenceManager.get(SLIDER_DPAD_SEEK_IN_VIDEO),
        showDateTopLeft = PreferenceManager.get(SLIDER_SHOW_DATE_TOP_LEFT)
    )
    ViewModelProvider(requireActivity())[MediaSliderViewModel::class.java].configuration = config
    findNavController().navigate(R.id.action_to_photo_slider, ImmichMediaSliderArgs(timelineView = story).toBundle())
}

fun Fragment.openPerson(id: String, name: String?) =
    findNavController().navigate(R.id.personAssetsFragment, bundleOf("personId" to id, "personName" to (name ?: "")))

fun Fragment.openAlbum(id: String, name: String) =
    findNavController().navigate(R.id.albumDetailsFragment, bundleOf("albumId" to id, "albumName" to name))

fun Fragment.openPlace(city: String) =
    findNavController().navigate(R.id.plusGridFragment, bundleOf(PlusGridFragment.ARG_CITY to city))

/** Shows a QR code that opens the photo on a phone (Immich share link, valid 7 days). */
fun Fragment.sendToPhone(assetId: String) = sendToPhone(listOf(assetId))

fun Fragment.sendToPhone(assetIds: List<String>) {
    if (assetIds.isEmpty()) return
    showShareQr(if (assetIds.size == 1) "1 photo" else "${assetIds.size} photos") { PlusApi.get().shareUrl(assetIds) }
}

fun Fragment.sendAlbumToPhone(albumId: String, albumName: String) =
    showShareQr("Album: $albumName") { PlusApi.get().shareAlbumUrl(albumId) }

private fun Fragment.showShareQr(what: String, makeLink: suspend () -> arrow.core.Either<String, String>) {
    val ctx = requireContext()
    lifecycleScope.launch {
        val result = withContext(Dispatchers.IO) { makeLink() }
        if (!isAdded) return@launch
        result.fold(
            { Toast.makeText(ctx, "Could not create link: $it", Toast.LENGTH_LONG).show() },
            { url ->
                val box = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setBackgroundColor(Color.WHITE)
                    setPadding(ctx.dp(28), ctx.dp(24), ctx.dp(28), ctx.dp(20))
                    addView(TextView(ctx).apply {
                        text = "Scan with your phone\n$what"
                        textSize = 22f
                        setTextColor(Color.BLACK)
                        gravity = Gravity.CENTER
                    })
                    addView(ImageView(ctx).apply { setImageDrawable(QrCodeDrawable(QrData.Url(url))) },
                        LinearLayout.LayoutParams(ctx.dp(300), ctx.dp(300)).apply { topMargin = ctx.dp(12) })
                    addView(TextView(ctx).apply {
                        text = "$url\nLink works for 7 days"
                        textSize = 13f
                        setTextColor(Color.DKGRAY)
                        gravity = Gravity.CENTER
                        setPadding(0, ctx.dp(10), 0, 0)
                    })
                }
                AlertDialog.Builder(ctx).setView(box).show()
            }
        )
    }
}

/** Text input dialog for the TV keyboard. */
fun Fragment.askText(title: String, button: String = "Search", initial: String = "", onText: (String) -> Unit) {
    val ctx = requireContext()
    val input = EditText(ctx).apply {
        hint = title
        setText(initial)
        setSelection(initial.length)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        textSize = 20f
    }
    val dialog = AlertDialog.Builder(ctx)
        .setTitle(title)
        .setView(input)
        .setPositiveButton(button) { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onText) }
        .setNegativeButton("Cancel", null)
        .create()
    input.setOnEditorActionListener { _, action, event ->
        val enter = action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_DONE ||
            event?.keyCode == KeyEvent.KEYCODE_ENTER
        if (enter) {
            dialog.dismiss()
            input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onText)
        }
        enter
    }
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    dialog.show()
    input.requestFocus()
}
