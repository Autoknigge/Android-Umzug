package de.autoknigge.androidumzug

import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import net.lingala.zip4j.io.inputstream.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Anrufliste sichern und zurückspielen (Ausnahme "Sicherung und Wiederherstellung").
 * Die Liste wird mit einem eigenen Passwort verschlüsselt (AES-256-GCM), unabhängig vom ZIP-Passwort.
 */
object Anrufe {
    const val DATEI = "Anrufe/anrufliste.enc"
    private const val KOPF = "AUC1"
    private const val RUNDEN = 150_000

    /** Mindestens 6 Zeichen, mit Groß- und Kleinbuchstaben und Zahlen. */
    fun fehler(pw: String): String? = when {
        pw.length < 6 -> "Mindestens 6 Zeichen."
        pw.none { it.isUpperCase() } -> "Bitte auch mindestens einen Großbuchstaben verwenden."
        pw.none { it.isLowerCase() } -> "Bitte auch mindestens einen Kleinbuchstaben verwenden."
        pw.none { it.isDigit() } -> "Bitte auch mindestens eine Zahl verwenden."
        schwach(pw) -> "Dieses Passwort ist zu leicht zu erraten. Bitte etwas Eigenes wählen."
        else -> null
    }

    private val HAEUFIG = setOf("passwort", "password", "kennwort", "geheim", "secret", "admin", "welcome", "willkommen",
        "hallo", "test", "umzug", "android", "handy", "letmein", "iloveyou", "qwertz", "qwerty", "abcdef", "abcdefg", "asdfgh", "zxcvbn")
    private val FOLGEN = listOf("1234", "2345", "3456", "4567", "5678", "6789", "0123", "abcd", "bcde", "cdef", "qwer", "wert", "asdf", "yxcv", "zxcv")

    /** Offensichtlich erratbar: bekannte Wörter, Wiederholungen, Zahlen-/Tastenfolgen. */
    private fun schwach(pw: String): Boolean {
        val klein = pw.lowercase()
        val wort = klein.filter { it.isLetter() }
        return pw.toSet().size <= 2 || wort in HAEUFIG || FOLGEN.any { it in klein } ||
            HAEUFIG.any { wort.startsWith(it) && wort.length <= it.length + 1 }
    }

    private fun key(pw: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(pw, salt, RUNDEN, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    fun verschluesseln(klar: ByteArray, pw: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(pw, salt), GCMParameterSpec(128, iv))
        return KOPF.toByteArray() + salt + iv + c.doFinal(klar)
    }

    fun entschluesseln(daten: ByteArray, pw: CharArray): ByteArray {
        if (daten.size < 4 + 16 + 12 + 16 || String(daten, 0, 4) != KOPF) throw IllegalStateException("Keine gültige Anruflisten-Sicherung")
        val salt = daten.copyOfRange(4, 20)
        val iv = daten.copyOfRange(20, 32)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(pw, salt), GCMParameterSpec(128, iv))
        return try {
            c.doFinal(daten, 32, daten.size - 32)
        } catch (e: javax.crypto.AEADBadTagException) {
            throw IllegalStateException("Falsches Passwort für die Anrufliste")
        }
    }

    fun sichern(c: Context, zip: Zip, report: Report, pw: CharArray?) {
        if (pw == null) throw IllegalStateException("Ohne Passwort wird die Anrufliste nicht gesichert")
        val list = Daten.rows(c, CallLog.Calls.CONTENT_URI)
        val json = JSONArray(list).toString()
        zip.add(DATEI, verschluesseln(json.toByteArray(Charsets.UTF_8), pw).inputStream())
        report.add("Anrufe (mit eigenem Passwort verschlüsselt): ${list.size}")
    }

    private fun schluessel(o: JSONObject) = o.optString("number") + "|" + o.optLong("date") + "|" + o.optInt("type")

    /** Trägt fehlende Anrufe ins Anrufprotokoll ein. Vorhandene bleiben unberührt. */
    fun zurueck(c: Context, input: InputStream, zipPw: CharArray?, anrufPw: CharArray): String {
        var blob: ByteArray? = null
        ZipInputStream(input, zipPw).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.fileName == DATEI) blob = z.readBytes()
            }
        }
        val daten = blob ?: throw IllegalStateException("Keine Anruflisten-Sicherung in dieser ZIP")
        val a = JSONArray(String(entschluesseln(daten, anrufPw), Charsets.UTF_8))
        val vorhanden = Daten.rows(c, CallLog.Calls.CONTENT_URI).map { schluessel(it) }.toHashSet()
        var neu = 0
        var da = 0
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (!vorhanden.add(schluessel(o))) { da++; continue }
            val v = ContentValues().apply {
                put(CallLog.Calls.NUMBER, o.optString("number"))
                put(CallLog.Calls.DATE, o.optLong("date"))
                put(CallLog.Calls.DURATION, o.optLong("duration"))
                put(CallLog.Calls.TYPE, o.optInt("type"))
                put(CallLog.Calls.NEW, 0)
                if (o.has("name") && !o.isNull("name")) put(CallLog.Calls.CACHED_NAME, o.optString("name"))
            }
            if (c.contentResolver.insert(CallLog.Calls.CONTENT_URI, v) != null) neu++
        }
        return "Neue Einträge in der Anrufliste: $neu\nSchon vorhanden: $da"
    }
}
