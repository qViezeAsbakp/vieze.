package com.vieze.gestos

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Pequeños ayudantes para construir las pantallas con el mismo estilo. */
object Ui {
    val BG = Color.parseColor("#0F1218")
    val CARD = Color.parseColor("#181C25")
    val MUTED = Color.parseColor("#9AA4B5")
    val ACCENT = Color.parseColor("#3B6EF0")
    val OK = Color.parseColor("#3CCF8E")
    val ERR = Color.parseColor("#FF6B6B")

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun text(c: Context, s: String, size: Float = 15f, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(c).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

    fun button(c: Context, s: String, primary: Boolean = false, onClick: () -> Unit) = Button(c).apply {
        text = s; isAllCaps = false; textSize = 15f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(c, 10).toFloat()
            setColor(if (primary) ACCENT else Color.parseColor("#2A3142"))
        }
        setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10))
        setOnClickListener { onClick() }
    }

    fun card(c: Context, vararg children: View) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { cornerRadius = dp(c, 14).toFloat(); setColor(CARD) }
        setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
        children.forEach { addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 6) }) }
    }

    fun column(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(c, 18), dp(c, 24), dp(c, 18), dp(c, 24))
        setBackgroundColor(BG)
    }

    fun LinearLayout.addSpaced(v: View) =
        addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 14) })
}
