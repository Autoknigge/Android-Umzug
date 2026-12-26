package de.autoknigge.androidumzug

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Gemeinsame Farben und kleine Bausteine für die Bildschirme. */
object Ui {
    // Grün mit Gold: tiefes Waldgrün als Hintergrund, goldene Überschriften, cremefarbener Text.
    val BG_TOP = Color.parseColor("#1A4030")
    val BG_BOTTOM = Color.parseColor("#071811")
    val BG = Color.parseColor("#142C1F")
    val SURFACE = Color.parseColor("#16422F")
    val SURFACE2 = Color.parseColor("#1F5A40")

    class TileColors(val fill: Int, val title: Int, val text: Int)

    /** Farbfolge Gold, Orange, Rot, Grün, Braun. */
    val FARBEN = listOf("#F4BC4E", "#ED9D0B", "#F68A06", "#F4660B", "#D24E01", "#E02F1B", "#94141A",
        "#5BB450", "#3B8132", "#1F5220", "#96571F", "#74400F", "#512408")

    fun farbe(hex: String): TileColors {
        val c = Color.parseColor(hex)
        val hell = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c) > 130
        val t = Color.parseColor(if (hell) "#281402" else "#FFECB0")
        return TileColors(c, t, t)
    }

    val KOPF = farbe("#3B8132")

    val INK = Color.parseColor("#FFE27A")
    val MUTED = Color.parseColor("#E6C566")
    val GOLD = Color.parseColor("#FFCF4A")
    val ACCENT = Color.parseColor("#FFCF4A")
    val ON_ACCENT = Color.parseColor("#0A3B2A")
    val LINE = Color.parseColor("#66FFCF4A")
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun round(ctx: Context, color: Int, radiusDp: Int, stroke: Boolean = true): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
            if (stroke) setStroke(dp(ctx, 1), LINE)
        }

    private fun mix(a: Int, b: Int, f: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
    )

    /** 3D-Kachel: Schatten, Seitenkante, schwarzer Rand mit feiner Goldlinie, gewölbte Fläche. */
    fun tile3d(ctx: Context, fill: Int, faceColors: IntArray? = null, radiusDp: Int = 18): LayerDrawable {
        fun px(v: Int) = dp(ctx, v)
        fun box(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }
        val face = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            faceColors ?: intArrayOf(mix(fill, Color.WHITE, 0.55f), mix(fill, Color.WHITE, 0.2f), fill,
                mix(fill, Color.BLACK, 0.25f), mix(fill, Color.BLACK, 0.5f))
        ).apply { cornerRadius = px(radiusDp - 4).toFloat() }
        val ld = LayerDrawable(arrayOf(
            box(Color.parseColor("#99000000"), radiusDp),
            box(mix(fill, Color.BLACK, 0.65f), radiusDp),
            box(Color.parseColor("#060606"), radiusDp),
            box(Color.parseColor("#E8C25C"), radiusDp - 2),
            box(Color.parseColor("#060606"), radiusDp - 3),
            face
        ))
        ld.setLayerInset(0, px(4), px(7), 0, 0)
        ld.setLayerInset(1, 0, px(4), px(4), px(3))
        ld.setLayerInset(2, 0, 0, px(4), px(7))
        ld.setLayerInset(3, px(2), px(2), px(6), px(9))
        ld.setLayerInset(4, px(3), px(3), px(7), px(10))
        ld.setLayerInset(5, px(4), px(4), px(8), px(11))
        return ld
    }

    /** Rollbarer Bildschirm mit Hintergrundverlauf. */
    fun screen(a: android.app.Activity): Pair<android.widget.ScrollView, LinearLayout> {
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 24), dp(a, 12), dp(a, 24), dp(a, 24))
        }
        val scroll = android.widget.ScrollView(a).apply {
            background = gradient()
            addView(box)
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        a.window.decorView.setBackgroundColor(BG_TOP)
        a.setContentView(scroll)
        return scroll to box
    }

    /** Kachel drückt sich beim Antippen ein Stück nach unten. */
    fun pressEffect(ctx: Context, v: View) {
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> view.translationY = dp(ctx, 3).toFloat()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.translationY = 0f
            }
            false
        }
    }

    /** Hintergrund mit sanftem Verlauf von oben nach unten. */
    fun gradient(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(BG_TOP, BG_BOTTOM))

    fun text(ctx: Context, s: String, size: Float, color: Int, bold: Boolean): TextView =
        TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) {
                // Moderne, kräftige Schrift für Überschriften und Knöpfe.
                setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            }
        }

    val GOLD_FACE = intArrayOf(Color.parseColor("#FFF0A8"), Color.parseColor("#FFCF4A"), Color.parseColor("#9A7220"))
    val GREEN_FACE = intArrayOf(Color.parseColor("#2C7A58"), Color.parseColor("#17513A"), Color.parseColor("#0B2C1F"))

    val PANEL_FACE = intArrayOf(Color.parseColor("#1D5039"), Color.parseColor("#12301F"), Color.parseColor("#0A1D14"))

    /** Dunkles 3D-Feld mit goldenem Rand für Textfelder und Listeneinträge. */
    fun panel(ctx: Context, v: View) {
        v.background = tile3d(ctx, BG, PANEL_FACE, 14)
        v.setPadding(dp(ctx, 17), dp(ctx, 13), dp(ctx, 20), dp(ctx, 20))
    }

    /** Kopf eines Werkzeug-Bildschirms in der Farbe der Kachel auf der Startseite (goldener 3D-Rand, Farbverlauf). */
    fun header(ctx: Context, title: String, sub: String, colors: TileColors): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            background = tile3d(ctx, colors.fill, null, 18)
            setPadding(dp(ctx, 21), dp(ctx, 14), dp(ctx, 24), dp(ctx, 20))
            addView(text(ctx, title, 20f, colors.title, true).apply { gravity = android.view.Gravity.CENTER })
            addView(text(ctx, sub, 13f, colors.text, false).apply { gravity = android.view.Gravity.CENTER },
                LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(ctx, 3) })
        }

    /** Farben der normalen Knöpfe, der Reihe nach (wie die Kacheln im PDF-Profi). */
    private val KNOPF_FARBEN = listOf("#ED9D0B", "#5BB450", "#96571F", "#3B8132", "#E02F1B")
    private var knopfNr = 0

    /** Macht aus einem Button einen 3D-Schaltknopf (golden = wichtig, sonst farbig der Reihe nach). */
    fun style3d(ctx: Context, b: Button, primary: Boolean, radiusDp: Int = 14) {
        b.isAllCaps = false
        if (primary) {
            b.setTextColor(ON_ACCENT)
            b.background = tile3d(ctx, ACCENT, GOLD_FACE, radiusDp)
        } else {
            val f = farbe(KNOPF_FARBEN[knopfNr++ % KNOPF_FARBEN.size])
            b.setTextColor(f.title)
            b.background = tile3d(ctx, f.fill, null, radiusDp)
        }
        b.setPadding(dp(ctx, 17), dp(ctx, 14), dp(ctx, 20), dp(ctx, 20))
        b.stateListAnimator = null
        pressEffect(ctx, b)
    }

    val RED_FACE = intArrayOf(Color.parseColor("#FF8F7E"), Color.parseColor("#E03A2B"), Color.parseColor("#7A140D"))

    /** Kleiner roter 3D-Stopp-Knopf. */
    fun stopButton(ctx: Context, label: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = tile3d(ctx, Color.parseColor("#5C0F0A"), RED_FACE, 14)
            setPadding(dp(ctx, 10), dp(ctx, 14), dp(ctx, 12), dp(ctx, 20))
            stateListAnimator = null
            pressEffect(ctx, this)
            setOnClickListener { onClick() }
        }

    fun button(ctx: Context, label: String, primary: Boolean, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = label
            textSize = 16f
            style3d(ctx, this, primary)
            setOnClickListener { onClick() }
        }
}
