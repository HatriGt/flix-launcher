package com.flix.launcher

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView

/**
 * The picture each Nuvio profile shows as its face. One of sixteen bundled portraits can be
 * chosen during setup or in Settings, kept per profile on this TV. A profile with none chosen
 * shows its picture from Nuvio, or [DEFAULT] if it has none.
 */
object ProfilePicture {
    const val COUNT = 16

    /** The picture a profile shows until one is chosen: the curly-haired listener with headphones. */
    const val DEFAULT = 4

    /** The bundled portraits, in the order the picker shows them. */
    val all: List<Int> = listOf(
        R.drawable.avatar_01, R.drawable.avatar_02, R.drawable.avatar_03, R.drawable.avatar_04,
        R.drawable.avatar_05, R.drawable.avatar_06, R.drawable.avatar_07, R.drawable.avatar_08,
        R.drawable.avatar_09, R.drawable.avatar_10, R.drawable.avatar_11, R.drawable.avatar_12,
        R.drawable.avatar_13, R.drawable.avatar_14, R.drawable.avatar_15, R.drawable.avatar_16,
    )

    private fun prefs(context: Context) = context.getSharedPreferences("profile_pictures", Context.MODE_PRIVATE)

    private fun chosen(context: Context, profile: NuvioAccount.Profile): Int? =
        prefs(context).getInt("p${profile.index}", -1).takeIf { it in 0 until COUNT }

    /** Whether the profile shows its Nuvio picture: it has one and no portrait was picked here. */
    fun usesNuvio(context: Context, profile: NuvioAccount.Profile): Boolean =
        profile.picture != null && chosen(context, profile) == null

    /** 0-based picture index for [profile]: the stored choice, else [DEFAULT]. */
    fun indexFor(context: Context, profile: NuvioAccount.Profile): Int = chosen(context, profile) ?: DEFAULT

    fun set(context: Context, profile: NuvioAccount.Profile, index: Int) {
        prefs(context).edit().putInt("p${profile.index}", index.coerceIn(0, COUNT - 1)).apply()
    }

    fun useNuvio(context: Context, profile: NuvioAccount.Profile) {
        prefs(context).edit().remove("p${profile.index}").apply()
    }

    fun drawable(context: Context, profile: NuvioAccount.Profile): Drawable? =
        if (usesNuvio(context, profile)) nuvio(context, profile) else context.getDrawable(all[indexFor(context, profile)])

    /** The Nuvio picture on its colour; the default portrait stays if it can't be loaded. */
    fun nuvio(context: Context, profile: NuvioAccount.Profile): Drawable =
        RemoteFace(profile.color, context.getDrawable(all[DEFAULT])!!).also { face ->
            profile.picture?.let { url -> Images.get(url, (178 * context.resources.displayMetrics.density).toInt()) { face.show(it) } }
        }

    /** A downloaded picture, cropped to fill whatever it is drawn into. */
    private class RemoteFace(private val color: Int, private val fallback: Drawable) : Drawable() {
        private var bitmap: android.graphics.Bitmap? = null
        private var failed = false
        private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

        fun show(loaded: android.graphics.Bitmap?) {
            bitmap = loaded; failed = loaded == null
            invalidateSelf()
        }

        override fun draw(canvas: android.graphics.Canvas) {
            if (failed) { fallback.bounds = bounds; fallback.draw(canvas); return }
            canvas.drawColor(color)
            val b = bitmap ?: return
            val side = minOf(b.width, b.height)
            val left = (b.width - side) / 2
            val top = (b.height - side) / 2
            canvas.drawBitmap(b, android.graphics.Rect(left, top, left + side, top + side), bounds, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** Shows [profile]'s picture in [view], clipped to a circle. */
    fun into(view: ImageView, profile: NuvioAccount.Profile) {
        view.setImageDrawable(drawable(view.context, profile))
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        circle(view)
    }

    /** Clips any view to a circle, for a picture or its focus ring. */
    fun circle(view: View) {
        view.clipToOutline = true
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, v.width, v.height)
        }
    }

    /** A white ring drawn over the picture while focused. */
    fun ring(dp: Float): Drawable = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL; setStroke((3 * dp).toInt(), android.graphics.Color.WHITE)
        })
        addState(intArrayOf(), android.graphics.drawable.ColorDrawable(0))
    }
}
