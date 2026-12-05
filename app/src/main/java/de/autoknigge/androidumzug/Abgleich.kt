package de.autoknigge.androidumzug

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds as K
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.util.Base64
import net.lingala.zip4j.io.inputstream.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

/** Ein Datenfeld eines Kontakts (Nummer, E-Mail, Adresse ...). */
class Feld(val json: JSONObject) {
    val mime: String = json.optString(Data.MIMETYPE)
    private val raw = json.optString("data1", "").trim()
    val wert: String = when (mime) {
        K.Phone.CONTENT_ITEM_TYPE -> {
            val n = raw.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
            if (n.startsWith("+49")) "0" + n.drop(3) else if (n.startsWith("0049")) "0" + n.drop(4) else n
        }
        K.Event.CONTENT_ITEM_TYPE -> raw + "/" + json.optString("data2")
        else -> raw.lowercase()
    }
    private val hatLabel = mime == K.Phone.CONTENT_ITEM_TYPE || mime == K.Email.CONTENT_ITEM_TYPE ||
        mime == K.StructuredPostal.CONTENT_ITEM_TYPE
    val label: String = if (!hatLabel) "" else json.optString("data2") + "|" + json.optString("data3", "")
    val werteKey = "$mime|$wert"
    val key = "$werteKey|$label"

    fun anzeige(c: Context): String {
        val type = json.optInt("data2", 0)
        val custom = json.optString("data3", "")
        val art = when (mime) {
            K.Phone.CONTENT_ITEM_TYPE -> K.Phone.getTypeLabel(c.resources, type, custom).toString()
            K.Email.CONTENT_ITEM_TYPE -> "E-Mail " + K.Email.getTypeLabel(c.resources, type, custom)
            K.StructuredPostal.CONTENT_ITEM_TYPE -> "Adresse " + K.StructuredPostal.getTypeLabel(c.resources, type, custom)
            K.Organization.CONTENT_ITEM_TYPE -> "Firma"
            K.Note.CONTENT_ITEM_TYPE -> "Notiz"
            K.Website.CONTENT_ITEM_TYPE -> "Webseite"
            K.Event.CONTENT_ITEM_TYPE -> "Datum"
            K.Nickname.CONTENT_ITEM_TYPE -> "Spitzname"
            else -> "Sonstiges"
        }
        return "$art: $raw"
    }
}

class Person(val name: String) {
    val felder = ArrayList<Feld>()
    var namensfeld: JSONObject? = null
    var foto: ByteArray? = null
    var stern = false
    var klingelton = ""
    val gruppen = LinkedHashSet<String>()
    /** Nur auf dem Handy: beschreibbarer Eintrag (-1 = keiner) und dessen Konto. */
    var ziel = -1L
    /** Nur ZIP: Zielkonto für neue Einträge. */
    var zielTyp: String? = null
    var zielName: String? = null
    var quelle = ""
    var getrennt = false
    var kontoTyp: String? = null
    var kontoName: String? = null
}

class Fall(val zip: Person, val handy: Person, val hinweis: String = "") {
    val neu: List<Feld>
    /** Gleicher Wert, andere Bezeichnung: Handy gegen ZIP. */
    val konflikte: List<Pair<Feld, Feld>>
    val fotoNeu = zip.foto != null && handy.foto == null
    val fotoVerschieden = zip.foto != null && handy.foto != null && !zip.foto.contentEquals(handy.foto)

    // Auswahl des Nutzers
    var aktion = 0 // 0 zusammenführen, 1 eigener Kontakt, 2 nichts
    val gewaehlt = HashSet<String>()
    val zipLabel = HashSet<String>()
    var zipFoto = false

    init {
        val n = ArrayList<Feld>()
        val k = ArrayList<Pair<Feld, Feld>>()
        for (f in zip.felder) {
            if (handy.felder.any { it.key == f.key }) continue
            val gleich = handy.felder.filter { it.werteKey == f.werteKey }
            if (gleich.size == 1 && zip.felder.count { it.werteKey == f.werteKey } == 1) k.add(gleich[0] to f) else n.add(f)
        }
        neu = n
        konflikte = k
        gewaehlt.addAll(n.map { it.key })
        zipFoto = fotoNeu
    }

    val unterschiedlich get() = neu.isNotEmpty() || konflikte.isNotEmpty() || fotoNeu || fotoVerschieden
}

class Roh(val kontakte: List<JSONObject>, val gruppen: Map<Long, String>)

data class Konto(val typ: String?, val name: String?) {
    val anzeige get() = if (typ == null) "Nur auf dem Gerät" else "$name ($typ)"
}

class Plan(val neu: List<Person>, val faelle: List<Fall>, val gleich: List<Fall>)

object Abgleich {
    private val messenger = listOf("whatsapp", "telegram", "securesms", "signal", "viber", "threema")
    private val vergleichbar = setOf(
        K.Phone.CONTENT_ITEM_TYPE, K.Email.CONTENT_ITEM_TYPE, K.StructuredPostal.CONTENT_ITEM_TYPE,
        K.Organization.CONTENT_ITEM_TYPE, K.Note.CONTENT_ITEM_TYPE, K.Website.CONTENT_ITEM_TYPE,
        K.Im.CONTENT_ITEM_TYPE, K.Nickname.CONTENT_ITEM_TYPE, K.Event.CONTENT_ITEM_TYPE,
        K.Relation.CONTENT_ITEM_TYPE, K.SipAddress.CONTENT_ITEM_TYPE
    )

    private fun istMessenger(konto: String) = messenger.any { konto.contains(it, true) }

    private fun istLokal(typ: String) = typ.isEmpty() || listOf("sim", "phone", "local", "device").any { typ.contains(it, true) }

    fun quelle(k: JSONObject): String {
        val typ = k.optString("konto")
        return when {
            typ.contains("sim", true) -> "SIM-Karte"
            istMessenger(typ) -> "Messenger-Apps"
            istLokal(typ) -> "Nur Gerät"
            else -> k.optString("kontoName").ifEmpty { "Konto" } + " (" + typ + ")"
        }
    }

    /**
     * Fasst Einträge mit gleichem Namen zusammen. Verschiedene echte Konten (z. B. privat und
     * Geschäft) bleiben getrennt; SIM, Gerät und Messenger werden angehängt.
     */
    private fun personen(kontakte: List<JSONObject>, gruppen: Map<Long, String>): List<Person> {
        val map = LinkedHashMap<String, Person>()
        val erste = HashMap<String, Person>()
        var ohne = 0
        fun rang(k: JSONObject) = k.optString("konto").let { if (istMessenger(it)) 2 else if (istLokal(it)) 1 else 0 }
        for (k in kontakte.sortedBy { rang(it) }) {
            val name = k.optString("name").trim()
            val n = if (name.isEmpty()) "#${ohne++}" else name.lowercase()
            val echt = rang(k) == 0
            val p = if (echt) map.getOrPut(n + "|" + quelle(k)) { Person(name).also { it.quelle = quelle(k) } }
            else erste[n] ?: map.getOrPut(n) { Person(name).also { it.quelle = quelle(k) } }
            erste.getOrPut(n) { p }
            val fremd = istMessenger(k.optString("konto"))
            if (!fremd && p.ziel < 0 && k.has("_id")) {
                p.ziel = k.getLong("_id")
                p.kontoTyp = k.optString("konto").ifEmpty { null }
                p.kontoName = k.optString("kontoName").ifEmpty { null }
            }
            val daten = k.getJSONArray("daten")
            var klein: ByteArray? = null
            for (i in 0 until daten.length()) {
                val d = daten.getJSONObject(i)
                val mime = d.optString(Data.MIMETYPE)
                when {
                    mime == K.StructuredName.CONTENT_ITEM_TYPE -> if (p.namensfeld == null) p.namensfeld = d
                    mime == K.Photo.CONTENT_ITEM_TYPE ->
                        klein = d.optJSONObject("data15")?.let { Base64.decode(it.optString("base64"), Base64.NO_WRAP) }
                    mime == K.GroupMembership.CONTENT_ITEM_TYPE -> gruppen[d.optLong("data1")]?.let { p.gruppen.add(it) }
                    mime in vergleichbar -> {
                        val f = Feld(d)
                        if (f.wert.isEmpty()) continue
                        val doppelt = p.felder.any { if (fremd) it.werteKey == f.werteKey else it.key == f.key }
                        if (!doppelt) p.felder.add(f)
                    }
                }
            }
            if (p.foto == null) {
                val gross = k.optString("foto")
                p.foto = if (gross.isNotEmpty()) Base64.decode(gross, Base64.NO_WRAP) else klein
            }
            if (k.optBoolean("stern")) p.stern = true
            if (p.klingelton.isEmpty()) p.klingelton = k.optString("klingelton")
        }
        return map.values.toList()
    }

    private fun gruppenNamen(a: JSONArray): Map<Long, String> = (0 until a.length()).map { a.getJSONObject(it) }
        .filter { it.optString("system_id").isEmpty() && it.optInt("deleted") == 0 && it.optString("title").isNotEmpty() }
        .associate { it.optLong("_id") to it.optString("title") }

    private fun vonHandy(c: Context): List<Person> {
        val data = Daten.rows(c, Data.CONTENT_URI).groupBy { it.optLong(Data.RAW_CONTACT_ID) }
        val raws = Daten.rows(c, RawContacts.CONTENT_URI, "${RawContacts.DELETED}=0")
        val list = raws.map { r ->
            val id = r.optLong(RawContacts._ID)
            val o = JSONObject().put("name", r.optString("display_name")).put("konto", r.optString(RawContacts.ACCOUNT_TYPE))
                .put("kontoName", r.optString(RawContacts.ACCOUNT_NAME)).put("_id", id)
                .put("daten", JSONArray(data[id].orEmpty()))
            Daten.grossesFoto(c, id)?.let { o.put("foto", Base64.encodeToString(it, Base64.NO_WRAP)) }
            o
        }
        return personen(list, gruppenNamen(JSONArray(Daten.rows(c, ContactsContract.Groups.CONTENT_URI))))
    }

    fun lesen(input: InputStream, password: CharArray?): Roh {
        var kontakte: String? = null
        var gruppen = "[]"
        ZipInputStream(input, password).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.fileName == "Kontakte/kontakte.json") kontakte = z.readBytes().toString(Charsets.UTF_8)
                if (e.fileName == "Kontakte/gruppen.json") gruppen = z.readBytes().toString(Charsets.UTF_8)
            }
        }
        val a = JSONObject(kontakte ?: throw IllegalStateException("Keine Kontaktsicherung in dieser ZIP")).getJSONArray("kontakte")
        return Roh((0 until a.length()).map { a.getJSONObject(it) }, gruppenNamen(JSONArray(gruppen)))
    }

    fun quellen(roh: Roh): List<String> = roh.kontakte.map { quelle(it) }.distinct().sorted()

    /** Konten, in die auf diesem Handy geschrieben werden kann. */
    fun konten(c: Context): List<Konto> {
        val rows = Daten.rows(c, RawContacts.CONTENT_URI, "${RawContacts.DELETED}=0") +
            Daten.rows(c, ContactsContract.Settings.CONTENT_URI)
        return listOf(Konto(null, null)) + rows
            .map { Konto(it.optString("account_type").ifEmpty { null }, it.optString("account_name").ifEmpty { null }) }
            .filter { k -> k.typ != null && !istMessenger(k.typ) && !istLokal(k.typ) }.distinct()
    }

    private fun namensTeile(s: String) = s.lowercase().split(' ', ',', '.', '-').filter { it.isNotEmpty() }.sorted()

    /** [auswahl]: gewählte Quellen mit Zielkonto (null = nur Gerät). */
    fun planen(c: Context, roh: Roh, auswahl: Map<String, Konto?>): Plan {
        val zip = personen(roh.kontakte.filter { quelle(it) in auswahl }, roh.gruppen)
        zip.forEach { p ->
            p.zielTyp = auswahl[p.quelle]?.typ
            p.zielName = auswahl[p.quelle]?.name
        }
        val handy = vonHandy(c)
        val namen = handy.filter { it.name.isNotEmpty() }.groupBy { it.name.lowercase() }
        val anzahl = zip.filter { it.name.isNotEmpty() }.groupingBy { it.name.lowercase() }.eachCount()
        val werte = HashMap<String, Person>()
        val teile = HashMap<List<String>, Person>()
        for (h in handy) {
            h.felder.filter { it.mime == K.Phone.CONTENT_ITEM_TYPE || it.mime == K.Email.CONTENT_ITEM_TYPE }
                .forEach { werte.getOrPut(it.werteKey) { h } }
            if (h.name.isNotEmpty()) teile.getOrPut(namensTeile(h.name)) { h }
        }
        val neu = ArrayList<Person>()
        val faelle = ArrayList<Fall>()
        val gleich = ArrayList<Fall>()
        fun einordnen(f: Fall) { if (f.unterschiedlich) faelle.add(f) else gleich.add(f) }
        for (p in zip) {
            val n = p.name.lowercase()
            val mehrfach = (anzahl[n] ?: 0) > 1
            p.getrennt = mehrfach
            if (p.name.isEmpty()) {
                val h = handy.firstOrNull { x -> x.name.isEmpty() && p.felder.all { f -> x.felder.any { it.key == f.key } } }
                if (h == null) neu.add(p) else einordnen(Fall(p, h))
                continue
            }
            val kandidaten = namen[n].orEmpty()
            val passend = kandidaten.firstOrNull { it.kontoName == (p.zielName ?: it.kontoName) && quelleGleich(p, it) }
                ?: if (!mehrfach) kandidaten.firstOrNull() else null
            if (passend != null) einordnen(Fall(p, passend))
            else if (kandidaten.isNotEmpty()) {
                // Gleicher Name in verschiedenen Konten: nie ungefragt mischen
                einordnen(Fall(p, kandidaten[0], "Gleicher Name, anderes Konto (${p.quelle})").also { it.aktion = 1 })
            } else {
                val aehnlich = teile[namensTeile(p.name)] ?: p.felder.firstNotNullOfOrNull { werte[it.werteKey] }
                if (aehnlich == null) neu.add(p)
                else faelle.add(Fall(p, aehnlich, "Mögliche Dopplung mit: ${aehnlich.name}").also { it.aktion = 1 })
            }
        }
        return Plan(neu, faelle, gleich)
    }

    private fun quelleGleich(zip: Person, handy: Person) = zip.quelle == handy.quelle

    private fun werte(d: JSONObject): ContentValues {
        val v = ContentValues()
        for (n in 1..14) {
            val key = "data$n"
            when (val x = d.opt(key)) {
                is String -> v.put(key, x)
                is Int -> v.put(key, x)
                is Long -> v.put(key, x)
            }
        }
        v.put(Data.MIMETYPE, d.optString(Data.MIMETYPE))
        return v
    }

    private fun anlegen(c: Context, p: Person, felder: List<Feld>, foto: ByteArray?, getrennt: Boolean): Long {
        val ops = ArrayList<ContentProviderOperation>()
        val raw = ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
            .withValue(RawContacts.ACCOUNT_TYPE, p.zielTyp).withValue(RawContacts.ACCOUNT_NAME, p.zielName)
        if (getrennt) raw.withValue(RawContacts.AGGREGATION_MODE, RawContacts.AGGREGATION_MODE_DISABLED)
        ops.add(raw.build())
        fun row(v: ContentValues) = ops.add(ContentProviderOperation.newInsert(Data.CONTENT_URI)
            .withValueBackReference(Data.RAW_CONTACT_ID, 0).withValues(v).build())
        val name = p.namensfeld
        if (name != null) row(werte(name)) else if (p.name.isNotEmpty()) row(ContentValues().apply {
            put(Data.MIMETYPE, K.StructuredName.CONTENT_ITEM_TYPE)
            put(K.StructuredName.DISPLAY_NAME, p.name)
        })
        felder.forEach { row(werte(it.json)) }
        if (foto != null) row(ContentValues().apply {
            put(Data.MIMETYPE, K.Photo.CONTENT_ITEM_TYPE)
            put(K.Photo.PHOTO, foto)
        })
        val res = c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        return ContentUris.parseId(res[0].uri!!)
    }

    private fun gruppe(c: Context, titel: String, typ: String?, konto: String?): Long {
        val G = ContactsContract.Groups.CONTENT_URI
        Daten.rows(c, G).firstOrNull {
            it.optString("title") == titel && it.optInt("deleted") == 0 &&
                it.optString("account_type").ifEmpty { null } == typ && it.optString("account_name").ifEmpty { null } == konto
        }?.let { return it.optLong("_id") }
        val v = ContentValues().apply {
            put("title", titel); put("account_type", typ); put("account_name", konto); put("group_visible", 1)
        }
        return ContentUris.parseId(c.contentResolver.insert(G, v)!!)
    }

    /** Favorit, Gruppen und Klingelton ergänzen; entfernt nie etwas. */
    private fun extras(c: Context, p: Person, id: Long, typ: String?, konto: String?, vorhanden: Person?, toene: Map<String, android.net.Uri>) {
        val raw = ContentUris.withAppendedId(RawContacts.CONTENT_URI, id)
        if (p.stern && vorhanden?.stern != true) {
            c.contentResolver.update(raw, ContentValues().apply { put(RawContacts.STARRED, 1) }, null, null)
        }
        for (g in p.gruppen) {
            if (vorhanden?.gruppen?.contains(g) == true) continue
            val gid = gruppe(c, g, typ, konto)
            c.contentResolver.insert(Data.CONTENT_URI, ContentValues().apply {
                put(Data.RAW_CONTACT_ID, id)
                put(Data.MIMETYPE, K.GroupMembership.CONTENT_ITEM_TYPE)
                put(K.GroupMembership.GROUP_ROW_ID, gid)
            })
        }
        val ton = toene[p.klingelton]
        if (ton != null) {
            RawContacts.getContactLookupUri(c.contentResolver, raw)?.let { lookup ->
                ContactsContract.Contacts.lookupContact(c.contentResolver, lookup)?.let { contact ->
                    c.contentResolver.update(contact, ContentValues().apply { put(ContactsContract.Contacts.CUSTOM_RINGTONE, ton.toString()) }, null, null)
                }
            }
        }
    }

    fun anwenden(c: Context, plan: Plan, toene: Map<String, android.net.Uri>): String {
        var angelegt = 0
        var ergaenzt = 0
        var ausgelassen = 0
        val fehler = ArrayList<String>()
        fun sicher(name: String, job: () -> Unit) {
            try { job() } catch (e: Exception) { fehler.add("${name.ifEmpty { "(ohne Name)" }}: ${e.message}") }
        }
        for (p in plan.neu) sicher(p.name) {
            val id = anlegen(c, p, p.felder, p.foto, p.getrennt)
            angelegt++
            extras(c, p, id, p.zielTyp, p.zielName, null, toene)
        }
        for (f in plan.faelle + plan.gleich) sicher(f.zip.name) {
            if (f.aktion == 2) { ausgelassen++; return@sicher }
            if (f.aktion == 1) {
                val id = anlegen(c, f.zip, f.zip.felder, f.zip.foto, true)
                angelegt++
                extras(c, f.zip, id, f.zip.zielTyp, f.zip.zielName, null, toene)
                return@sicher
            }
            val h = f.handy
            val add = f.neu.filter { it.key in f.gewaehlt }
            val foto = if (f.zipFoto) f.zip.foto else null
            var id = h.ziel
            var typ = h.kontoTyp
            var konto = h.kontoName
            if (id < 0) {
                // Nur Messenger-Einträge vorhanden: eigenen lokalen Eintrag anlegen
                if (add.isEmpty() && foto == null) return@sicher
                id = anlegen(c, f.zip, add, foto, false)
                typ = f.zip.zielTyp
                konto = f.zip.zielName
            } else {
                for (x in add) c.contentResolver.insert(Data.CONTENT_URI, werte(x.json).apply { put(Data.RAW_CONTACT_ID, id) })
                if (foto != null) {
                    val where = "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=?"
                    val args = arrayOf(id.toString(), K.Photo.CONTENT_ITEM_TYPE)
                    val v = ContentValues().apply { put(K.Photo.PHOTO, foto); put(Data.IS_SUPER_PRIMARY, 1) }
                    if (c.contentResolver.update(Data.CONTENT_URI, v, where, args) == 0) {
                        v.put(Data.RAW_CONTACT_ID, id)
                        v.put(Data.MIMETYPE, K.Photo.CONTENT_ITEM_TYPE)
                        c.contentResolver.insert(Data.CONTENT_URI, v)
                    }
                }
            }
            // Nur ausdrücklich gewählte Bezeichnungen ändern
            for ((alt, neu) in f.konflikte) {
                if (neu.werteKey !in f.zipLabel) continue
                val v = ContentValues().apply {
                    put("data2", neu.json.optInt("data2"))
                    put("data3", if (neu.json.has("data3")) neu.json.optString("data3") else null)
                }
                val n = c.contentResolver.update(ContentUris.withAppendedId(Data.CONTENT_URI, alt.json.optLong(Data._ID)), v, null, null)
                if (n == 0) fehler.add("${f.zip.name}: Bezeichnung nicht änderbar (${alt.anzeige(c)})")
            }
            if (add.isNotEmpty() || foto != null || f.zipLabel.isNotEmpty()) ergaenzt++
            extras(c, f.zip, id, typ, konto, h, toene)
        }

        // Kontrolle: Was aus der ZIP steht jetzt nicht auf dem Handy?
        val fehlt = ArrayList<String>()
        val jetzt = vonHandy(c).groupBy { it.name.lowercase() }
        val ausgelasseneNamen = plan.faelle.filter { it.aktion == 2 }.map { it.zip.name.lowercase() }.toSet()
        for (p in plan.neu + (plan.faelle + plan.gleich).map { it.zip }) {
            if (p.name.isEmpty() || p.name.lowercase() in ausgelasseneNamen) continue
            val ziele = plan.faelle.filter { it.zip === p && it.aktion == 0 }.map { it.handy.name.lowercase() } + p.name.lowercase()
            val da = ziele.flatMap { jetzt[it].orEmpty() }.flatMap { it.felder }.map { it.werteKey }.toSet()
            p.felder.filter { it.werteKey !in da }.forEach { fehlt.add("${p.name}: ${it.anzeige(c)}") }
        }
        return "Neu angelegt: $angelegt\nErgänzt: $ergaenzt\nUnverändert gleich: ${plan.gleich.size}\nNicht übernommen: $ausgelassen\n" +
            "Fehler: ${fehler.size}\n${fehler.take(15).joinToString("\n")}\n\n" +
            "Laut Kontrolle fehlen: ${fehlt.size}\n${fehlt.take(30).joinToString("\n")}"
    }
}
