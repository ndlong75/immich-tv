package nl.giejay.android.tv.immich.plus

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.leanback.widget.Presenter
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import nl.giejay.android.tv.immich.api.model.Album
import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.android.tv.immich.api.model.Memory
import nl.giejay.android.tv.immich.api.model.Person
import nl.giejay.android.tv.immich.api.util.ApiUtil

/** Everything the extra screens show in a row. */
sealed class PlusItem {
    data class Photo(val asset: Asset, val group: List<Asset>) : PlusItem()
    data class MemoryItem(val memory: Memory, val label: String) : PlusItem()
    data class PersonItem(val person: Person) : PlusItem()
    data class PlaceItem(val city: String, val cover: Asset) : PlusItem()
    data class AlbumItem(val album: Album) : PlusItem()
    data class Chip(val label: String, val primary: Boolean = false, val onClick: () -> Unit) : PlusItem()
}

internal fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/**
 * One rounded image card with an optional caption, Google Photos style:
 * no frame at rest, a soft zoom and a white ring on focus.
 */
class PlusCardPresenter(
    private val widthDp: Int,
    private val heightDp: Int,
    private val circle: Boolean = false,
    private val captionInside: Boolean = true,
    private val preview: Boolean = false
) : Presenter() {

    override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
        val ctx = parent.context
        val w = ctx.dp(widthDp)
        val h = ctx.dp(heightDp)
        val radius = if (circle) h / 2f else ctx.dp(14).toFloat()

        val frame = FrameLayout(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(w, h)
            background = GradientDrawable().apply { setColor(Color.parseColor("#2A2A2E")); cornerRadius = radius }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
            clipToOutline = true
        }
        val image = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(w, h))
        val ring = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT); cornerRadius = radius; setStroke(ctx.dp(3), Color.WHITE)
            }
            visibility = View.INVISIBLE
        }

        val caption = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = if (captionInside && heightDp >= 200) 22f else 14f
            if (captionInside) {
                setTypeface(typeface, Typeface.BOLD)
                setShadowLayer(8f, 0f, 1f, Color.BLACK)
                setPadding(ctx.dp(14), ctx.dp(24), ctx.dp(14), ctx.dp(10))
                background = GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(Color.parseColor("#B0000000"), Color.TRANSPARENT)
                )
            } else {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, ctx.dp(8), 0, 0)
            }
        }

        val root: View = if (captionInside) {
            frame.addView(caption, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            frame.addView(ring, FrameLayout.LayoutParams(w, h))
            frame
        } else {
            frame.addView(ring, FrameLayout.LayoutParams(w, h))
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(frame, LinearLayout.LayoutParams(w, h))
                addView(caption, LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
        root.isFocusable = true
        root.isFocusableInTouchMode = true
        root.setOnFocusChangeListener { v, has ->
            val s = if (has) 1.08f else 1f
            v.animate().scaleX(s).scaleY(s).setDuration(150).start()
            ring.visibility = if (has) View.VISIBLE else View.INVISIBLE
            caption.alpha = if (has || captionInside) 1f else 0.7f
        }
        return Holder(root, image, caption)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val vh = viewHolder as Holder
        val (url, text) = when (item) {
            is PlusItem.Photo -> thumb(item.asset.id) to null
            is PlusItem.MemoryItem -> thumb(item.memory.assets.firstOrNull()?.id) to item.label
            is PlusItem.PersonItem -> ApiUtil.getPersonThumbnail(item.person.id) to item.person.name
            is PlusItem.PlaceItem -> thumb(item.cover.id) to item.city
            is PlusItem.AlbumItem -> thumb(item.album.albumThumbnailAssetId) to item.album.albumName
            else -> null to null
        }
        vh.caption.text = text
        vh.caption.visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        val ctx = vh.view.context
        Glide.with(ctx).load(url)
            .format(DecodeFormat.PREFER_RGB_565)
            .override(ctx.dp(widthDp), ctx.dp(heightDp))
            .centerCrop()
            .transition(DrawableTransitionOptions.withCrossFade(180))
            .into(vh.image)
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) {
        val vh = viewHolder as Holder
        runCatching { Glide.with(vh.view.context).clear(vh.image) }
        vh.image.setImageDrawable(null)
    }

    private fun thumb(id: String?) = ApiUtil.getThumbnailUrl(id, if (preview) "preview" else "thumbnail")

    private class Holder(view: View, val image: ImageView, val caption: TextView) : ViewHolder(view)
}

/** Pill button: the search box and suggestion chips. */
class PlusChipPresenter : Presenter() {
    override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
        val ctx = parent.context
        val tv = TextView(ctx).apply {
            textSize = 17f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(22), ctx.dp(12), ctx.dp(22), ctx.dp(12))
            isFocusable = true
            isFocusableInTouchMode = true
            minWidth = ctx.dp(120)
        }
        tv.setOnFocusChangeListener { v, has -> style(v as TextView, has) }
        return ViewHolder(tv)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val chip = item as PlusItem.Chip
        val tv = viewHolder.view as TextView
        tv.text = if (chip.primary) "🔍  ${chip.label}" else chip.label
        tv.tag = chip.primary
        if (chip.primary) tv.minWidth = tv.context.dp(420)
        style(tv, tv.hasFocus())
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) {}

    private fun style(tv: TextView, focused: Boolean) {
        val primary = tv.tag == true
        tv.background = GradientDrawable().apply {
            cornerRadius = tv.context.dp(28).toFloat()
            setColor(
                when {
                    focused -> Color.WHITE
                    primary -> Color.parseColor("#3C3C42")
                    else -> Color.parseColor("#2A2A2E")
                }
            )
        }
        tv.setTextColor(if (focused) Color.parseColor("#202124") else Color.parseColor("#E8EAED"))
        tv.animate().scaleX(if (focused) 1.05f else 1f).scaleY(if (focused) 1.05f else 1f).setDuration(120).start()
    }
}
