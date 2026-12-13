package com.flix.launcher

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Flix's one pop-up. It is cut from the same cloth as Settings: the same warm near-black
 * gradient over the blurred home screen, the same rows (a soft glass highlight on focus, never a
 * white slab) and pill buttons. Every dialog in Flix builds on this, so none of them looks like
 * Android's stock alert box or like a different app.
 *
 *     FlixSheet(activity, "Title", "One line about it").apply {
 *         row("Option", "What it does") { … }
 *         buttons("Done" to { … })
 *     }.show()
 */
class FlixSheet(private val activity: Activity, title: String, message: String? = null, private val widthDp: Int = 520) {
    private val dp = activity.resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)

    /** Rows and any custom views go here, in order. */
    val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false; clipToPadding = false
        background = surface(dp)
        setPadding(px(20), px(22), px(20), px(16))
    }
    private var buttonBar: LinearLayout? = null
    private var focusButton = 0

    /** Which button starts focused; use it to start on Cancel when the first button can't be undone. */
    fun startOn(button: Int) = apply { focusButton = button }
    private var maxBodyHeight = -2

    init {
        panel.addView(label(title, 20f, bold = true).apply { setPadding(px(12), 0, px(12), 0) })
        if (message != null) panel.addView(label(message, 13f, alpha = 0.6f).apply {
            setLineSpacing(0f, 1.25f); setPadding(px(12), px(6), px(12), 0)
        })
    }

    /** Caps the list's height; longer lists scroll. */
    fun scrollAfter(heightDp: Int) = apply { maxBodyHeight = px(heightDp) }

    /**
     * A focusable row like the Settings list's: optional bare icon (never on a tile), a title, a
     * line under it and an optional note on the right (red for "In use"-style marks).
     */
    fun row(title: String, sub: String? = null, icon: Drawable? = null, note: String? = null, noteRed: Boolean = false,
            dismiss: Boolean = true, onClick: () -> Unit): View {
        val bg = GradientDrawable().apply { cornerRadius = 14 * dp; setColor(Color.TRANSPARENT) }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            background = bg
            minimumHeight = px(52)
            setPadding(px(12), px(8), px(14), px(8))
        }
        if (icon != null) row.addView(ImageView(activity).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(px(24), px(24)).apply { marginEnd = px(14) })
        row.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 15f))
            if (sub != null) addView(label(sub, 12f, alpha = 0.55f).apply { setPadding(0, px(2), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (note != null) row.addView(label(note, 12f, bold = true, alpha = if (noteRed) 1f else 0.6f).apply {
            if (noteRed) setTextColor(RED)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(12) })
        row.setOnFocusChangeListener { _, has ->
            bg.setColor(if (has) 0x24FFFFFF else Color.TRANSPARENT)
            bg.setStroke(px(1), if (has) 0x33FFFFFF else Color.TRANSPARENT)
        }
        row.setOnClickListener { if (dismiss) dialog.dismiss(); onClick() }
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (body.childCount > 0) topMargin = px(2) })
        return row
    }

    /** Any other content (a grid, a text box), placed in the list. */
    fun add(view: View, params: LinearLayout.LayoutParams = LinearLayout.LayoutParams(-1, -2)) = apply { body.addView(view, params) }

    /** A text box in Flix's style; [show] raises the TV keyboard for it. */
    fun input(hint: String, inputType: Int): EditText = EditText(activity).apply {
        this.hint = hint
        this.inputType = inputType
        setSingleLine()
        textSize = 15f
        setTextColor(Color.WHITE)
        setHintTextColor(0x66FFFFFF)
        setPadding(px(16), px(12), px(16), px(12))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = 12 * dp; setColor(0x1FFFFFFF); setStroke(px(1), 0x80FFFFFF.toInt()) })
            addState(intArrayOf(), GradientDrawable().apply { cornerRadius = 12 * dp; setColor(0x14FFFFFF); setStroke(px(1), 0x1FFFFFFF) })
        }
        keyboardFor = this
        body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { setMargins(px(12), px(6), px(12), px(4)) })
    }
    private var keyboardFor: EditText? = null

    /** Pill buttons along the bottom, the first one primary (Flix red). Each closes the sheet. */
    fun buttons(vararg actions: Pair<String, () -> Unit>) = apply {
        val bar = buttonBar ?: LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false; clipToPadding = false
            setPadding(px(8), px(14), px(8), px(4))
        }.also { buttonBar = it }
        actions.forEachIndexed { i, (text, action) ->
            bar.addView(button(text, primary = i == 0).apply { setOnClickListener { dialog.dismiss(); action() } },
                LinearLayout.LayoutParams(-2, -2).apply { if (bar.childCount > 0) marginStart = px(10) })
        }
    }

    fun show(): FlixSheet {
        val list = ScrollView(activity).apply { isVerticalScrollBarEnabled = false; addView(body) }
        panel.addView(list, LinearLayout.LayoutParams(-1, maxBodyHeight).apply { topMargin = px(if (body.childCount > 0) 14 else 0) })
        buttonBar?.let { panel.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(px(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && activity.windowManager.isCrossWindowBlurEnabled) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attributes = attributes.apply { blurBehindRadius = px(24) }
                setDimAmount(0.45f)
            }
            if (keyboardFor != null) setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        }
        // Rises in gently, as Settings does.
        panel.alpha = 0f; panel.translationY = 14 * dp
        panel.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(RowRecyclerView.EASE).start()
        dialog.setOnShowListener {
            val box = keyboardFor
            if (box != null) box.post {
                box.requestFocus()
                activity.getSystemService(InputMethodManager::class.java).showSoftInput(box, InputMethodManager.SHOW_IMPLICIT)
            } else (if (focusButton > 0) buttonBar?.getChildAt(focusButton) else firstFocusable(body) ?: buttonBar?.getChildAt(0))?.requestFocus()
        }
        keyboardFor?.setOnClickListener { activity.getSystemService(InputMethodManager::class.java).showSoftInput(it, InputMethodManager.SHOW_IMPLICIT) }
        dialog.show()
        return this
    }

    private fun firstFocusable(v: View): View? {
        if (v.isFocusable && v !== body) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) firstFocusable(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun button(text: String, primary: Boolean) = TextView(activity).apply {
        this.text = text
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        isFocusable = true
        setPadding(px(26), px(10), px(26), px(10))
        setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(INK, Color.WHITE)))
        background = StateListDrawable().apply {
            setEnterFadeDuration(120); setExitFadeDuration(120)
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = 100 * dp; setColor(Color.WHITE) })
            addState(intArrayOf(), GradientDrawable().apply {
                cornerRadius = 100 * dp
                if (primary) setColor(RED) else { setColor(0x14FFFFFF); setStroke(px(1), 0x2EFFFFFF) }
            })
        }
    }

    private fun label(value: String, size: Float, bold: Boolean = false, alpha: Float = 1f) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(Color.WHITE)
        this.alpha = alpha
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

    companion object {
        private const val RED = 0xFFE50914.toInt()
        private const val INK = 0xFF141414.toInt()

        /** The Settings page's own background, as a rounded card. */
        fun surface(dp: Float): Drawable = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFA170C0E.toInt(), 0xFC0C0A0C.toInt(), 0xFD09090A.toInt())).apply {
            cornerRadius = 20 * dp; setStroke((1 * dp).toInt(), 0x1AFFFFFF)
        }

        /**
         * An app's logo without the square its icon is painted on: the colour in the icon's
         * corner (its background) fades to transparent, leaving the mark itself. Icons already
         * transparent at the corner come back unchanged. Never put the result in a box.
         */
        fun bareLogo(context: android.content.Context, icon: Drawable, size: Int): Drawable {
            val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, size, size); icon.draw(android.graphics.Canvas(bmp))
            val bg = bmp.getPixel(2, 2)
            if (Color.alpha(bg) >= 200) {
                val px = IntArray(size * size); bmp.getPixels(px, 0, size, 0, 0, size, size)
                for (i in px.indices) {
                    val c = px[i]
                    val d = Math.abs(Color.red(c) - Color.red(bg)) + Math.abs(Color.green(c) - Color.green(bg)) + Math.abs(Color.blue(c) - Color.blue(bg))
                    val a = ((d - 24) * 255 / 60).coerceIn(0, 255)
                    px[i] = (Math.min(a, Color.alpha(c)) shl 24) or (c and 0xFFFFFF)
                }
                bmp.setPixels(px, 0, size, 0, 0, size, size)
            }
            return android.graphics.drawable.BitmapDrawable(context.resources, bmp)
        }
    }
}
