/*
 * MODUL: Ui.kt
 * APA INI: warna dan pembuat komponen layar (tombol, kartu, teks) tanpa library tambahan.
 * CARA KERJA: tema gelap dengan aksen kuning dan tombol besar, supaya terbaca di luar ruangan.
 */
package id.asep.interkom

import android.content.Context
import android.content.res.ColorStateList
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

object Palette {
    const val BACKGROUND = 0xFF111214.toInt()
    const val CARD = 0xFF1D1F23.toInt()
    const val TEXT = 0xFFF4F4F2.toInt()
    const val MUTED = 0xFFA5A7AC.toInt()
    const val OUTLINE = 0xFF55585E.toInt()
    const val AMBER = 0xFFFFC53D.toInt()
    const val ON_AMBER = 0xFF1A1400.toInt()
    const val GREEN = 0xFF6FD08C.toInt()
    const val RED = 0xFFC8372D.toInt()
    const val LOST = 0xFFFF8A80.toInt()
}

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

fun Context.box(fill: Int, stroke: Int? = null, radius: Int = 14) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}

fun Context.label(value: String, size: Float = 16f, color: Int = Palette.TEXT, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

/** A large glove-friendly button. */
fun Context.action(value: String, fill: Int, color: Int, stroke: Int? = null, height: Int = 64, onClick: () -> Unit) =
    label(value, 19f, color, bold = true).apply {
        gravity = Gravity.CENTER
        background = box(fill, stroke)
        minHeight = dp(height)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

fun LinearLayout.add(view: View, top: Int = 10, width: Int = MATCH_PARENT, height: Int = WRAP_CONTENT, weight: Float = 0f) {
    addView(view, LinearLayout.LayoutParams(width, height, weight).apply { topMargin = context.dp(top) })
}

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

/** Card with a title and subtitle on the left and a short tag on the right. */
fun Context.row(title: String, subtitle: String, tag: String, tagColor: Int, fill: Int = Palette.CARD, stroke: Int? = null) =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = box(fill, stroke, 12)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        val texts = column()
        texts.addView(label(title, 18f, bold = true))
        if (subtitle.isNotEmpty()) texts.addView(label(subtitle, 13f, Palette.MUTED))
        addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(label(tag, 13f, tagColor))
    }

/** A switch that says its state in words and colour; the stock one is hard to read on black. */
fun Context.toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
    textSize = 16f
    setTextColor(Palette.TEXT)
    minHeight = dp(64)
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    thumbTintList = ColorStateList(states, intArrayOf(Palette.AMBER, Palette.MUTED))
    trackTintList = ColorStateList(states, intArrayOf(Palette.AMBER, Palette.OUTLINE))
    show(title, checked, onChange)
}

/** Sets text and position without reporting the change as if the rider had tapped it. */
fun Switch.show(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    setOnCheckedChangeListener(null)
    isChecked = checked
    text = SpannableString("$title\n${if (checked) "NYALA" else "MATI"}").apply {
        setSpan(
            ForegroundColorSpan(if (checked) Palette.AMBER else Palette.MUTED),
            title.length + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }
    setOnCheckedChangeListener { _, on ->
        show(title, on, onChange)
        onChange(on)
    }
}
