package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView

/** Zeigt den Abgleich und fragt bei Unterschieden nach. Geschrieben wird erst nach "Übernehmen". */
class RestoreActivity : AdActivity() {
    companion object {
        var roh: Roh? = null
        var zip: Uri? = null
        var password: CharArray? = null
    }

    private var plan: Plan? = null
    private var konten: List<Konto> = emptyList()
    private val quellen = LinkedHashMap<String, Konto>()
    private val aus = HashSet<String>()
    private var index = -1
    private var busy = false
    private lateinit var box: LinearLayout
    private lateinit var scroll: ScrollView

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun add(v: View, top: Int = 8) =
        box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })
    private fun text(s: String, size: Float = 14f) = add(Ui.text(this, s, size, Ui.INK, false), 6)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(24))
        }
        window.decorView.setBackgroundColor(Ui.BG_TOP)
        scroll = ScrollView(this).apply {
            background = Ui.gradient()
            addView(box)
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(scroll)
        val r = roh ?: return finish()
        konten = Abgleich.konten(this)
        for (q in Abgleich.quellen(r)) {
            quellen[q] = konten.firstOrNull { q.startsWith(it.name ?: "\u0000") } ?: konten[0]
        }
        sources()
    }

    private fun sources() {
        head("Quellen", "Woher und wohin?")
        text("Haken = übernehmen. Darunter das Zielkonto für neue Kontakte.")
        for (q in quellen.keys) {
            add(CheckBox(this).apply {
                this.text = q
                setTextColor(Ui.INK)
                isChecked = q !in aus
                setOnCheckedChangeListener { _, v -> if (v) aus.remove(q) else aus.add(q) }
            }, 14)
            add(Ui.button(this, "Ziel: ${quellen[q]!!.anzeige}", false) {
                AlertDialog.Builder(this).setTitle("Zielkonto für $q")
                    .setItems(konten.map { it.anzeige }.toTypedArray()) { _, i -> quellen[q] = konten[i]; sources() }.show()
            }, 4)
        }
        add(Ui.button(this, "Vergleichen", true) { compare() }, 14)
        add(Ui.button(this, "Abbrechen", false) { finish() })
    }

    private fun compare() {
        val r = roh ?: return
        val auswahl = quellen.filterKeys { it !in aus }
        val app = applicationContext
        busy = true
        head("Bitte warten", "Kontakte werden verglichen")
        Thread {
            val result = try { Result.success(Abgleich.planen(app, r, auswahl)) } catch (e: Throwable) { Result.failure(e) }
            runOnUiThread {
                busy = false
                result.onSuccess { plan = it; index = -1; show() }.onFailure {
                    AlertDialog.Builder(this).setMessage("Abgebrochen: ${it.message}").setPositiveButton("OK") { _, _ -> finish() }.show()
                }
            }
        }.start()
    }

    private fun head(title: String, sub: String) {
        box.removeAllViews()
        scroll.scrollTo(0, 0)
        add(Ui.header(this, title, sub, Ui.KOPF), 0)
    }

    private fun show() {
        val p = plan ?: return finish()
        if (index < 0) {
            head("Abgleich", "Noch ist nichts verändert")
            text("Neu auf diesem Handy: ${p.neu.size}\nGleich vorhanden: ${p.gleich.size}\nMit Unterschieden: ${p.faelle.size}", 17f)
            add(Ui.button(this, if (p.faelle.isEmpty()) "Weiter" else "Unterschiede ansehen", true) { index = 0; show() }, 14)
            add(Ui.button(this, "Zurück zu den Quellen", false) { sources() })
        } else if (index < p.faelle.size) {
            fall(p.faelle[index], p.faelle.size)
        } else {
            head("Übernehmen?", "Letzter Schritt")
            text("Neue Kontakte: ${p.neu.size}\nZusammenführen: ${p.faelle.count { it.aktion == 0 }}\n" +
                "Eigener Kontakt: ${p.faelle.count { it.aktion == 1 }}\nNicht übernehmen: ${p.faelle.count { it.aktion == 2 }}\n\n" +
                "Bei gleichen Kontakten werden nur fehlende Favoriten, Gruppen und Klingeltöne ergänzt. Gelöscht wird nichts.", 16f)
            add(Ui.button(this, "Jetzt übernehmen", true) { apply() }, 14)
            add(Ui.button(this, "Zurück", false) { index = p.faelle.size - 1; show() })
            add(Ui.button(this, "Abbrechen", false) { finish() })
        }
    }

    private fun fall(f: Fall, total: Int) {
        head(f.zip.name.ifEmpty { "(ohne Name)" }, "${index + 1} von $total")
        if (f.hinweis.isNotEmpty()) add(Ui.text(this, f.hinweis, 15f, Ui.GOLD, true))
        text("Quelle in der ZIP: ${f.zip.quelle}\nAuf dem Handy: ${f.handy.quelle}")

        val group = RadioGroup(this)
        listOf("Zusammenführen", "Als eigenen Kontakt anlegen", "Nicht übernehmen").forEachIndexed { i, label ->
            group.addView(RadioButton(this).apply {
                id = 1000 + i
                this.text = label
                setTextColor(Ui.INK)
            })
        }
        group.check(1000 + f.aktion)
        group.setOnCheckedChangeListener { _, id -> f.aktion = id - 1000 }
        add(group)

        fun check(label: String, on: Boolean, change: (Boolean) -> Unit) = add(CheckBox(this).apply {
            this.text = label
            setTextColor(Ui.INK)
            isChecked = on
            setOnCheckedChangeListener { _, v -> change(v) }
        }, 4)

        if (f.neu.isNotEmpty()) {
            add(Ui.text(this, "Nur in der ZIP (angekreuzt = ergänzen)", 15f, Ui.GOLD, true), 14)
            for (x in f.neu) check(x.anzeige(this), x.key in f.gewaehlt) { v ->
                if (v) f.gewaehlt.add(x.key) else f.gewaehlt.remove(x.key)
            }
        }
        if (f.konflikte.isNotEmpty()) {
            add(Ui.text(this, "Andere Bezeichnung (angekreuzt = ZIP gilt)", 15f, Ui.GOLD, true), 14)
            for ((alt, neu) in f.konflikte) {
                check("Handy: ${alt.anzeige(this)}\nZIP: ${neu.anzeige(this)}", neu.werteKey in f.zipLabel) { v ->
                    if (v) f.zipLabel.add(neu.werteKey) else f.zipLabel.remove(neu.werteKey)
                }
            }
        }
        if (f.fotoNeu || f.fotoVerschieden) {
            add(Ui.text(this, "Foto", 15f, Ui.GOLD, true), 14)
            val row = LinearLayout(this)
            fun picture(label: String, bytes: ByteArray?) = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@RestoreActivity, label, 13f, Ui.INK, false))
                if (bytes != null) {
                    val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                    addView(ImageView(this@RestoreActivity).apply {
                        setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o))
                    }, LinearLayout.LayoutParams(dp(120), dp(120)))
                }
            }
            if (f.fotoVerschieden) row.addView(picture("Handy", f.handy.foto), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.addView(picture("ZIP", f.zip.foto), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            add(row)
            check("Foto aus der ZIP verwenden", f.zipFoto) { f.zipFoto = it }
        }
        if (f.handy.felder.isNotEmpty()) {
            add(Ui.text(this, "Schon auf dem Handy (bleibt)", 15f, Ui.GOLD, true), 14)
            text(f.handy.felder.joinToString("\n") { it.anzeige(this) }, 13f)
        }

        add(Ui.button(this, "Weiter", true) { index++; show() }, 14)
        add(Ui.button(this, "Alle restlichen zusammenführen", false) {
            // Die folgenden Fälle behalten die Vorauswahl: Fehlendes ergänzen, Vorhandenes behalten.
            index = plan?.faelle?.size ?: 0
            show()
        })
        add(Ui.button(this, "Zurück", false) { index--; show() })
    }

    private fun apply() {
        val p = plan ?: return
        val uri = zip ?: return
        val pw = password
        val app = applicationContext
        busy = true
        head("Bitte warten", "App geöffnet lassen")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        plan = null
        roh = null
        Thread {
            val result = try {
                val toene = contentResolver.openInputStream(uri)!!.use { Geraet.toeneAblegen(app, it, pw) }
                Abgleich.anwenden(app, p, toene)
            } catch (e: Throwable) {
                "Abgebrochen: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread {
                busy = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (!isFinishing && !isDestroyed) AlertDialog.Builder(this).setTitle("Ergebnis").setMessage(result)
                    .setCancelable(false).setPositiveButton("OK") { _, _ -> finish() }.show()
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (busy) return
        if (index >= 0 && plan != null) { index--; show() } else finish()
    }
}
