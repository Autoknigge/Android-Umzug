package de.autoknigge.androidumzug

/** Umzugsanleitung: in der App und als Textdatei in jeder ZIP. */
object Anleitung {
    val abschnitte = listOf(
        "Vor dem Export (altes Handy)" to
            "1. In WhatsApp und WhatsApp Business: Einstellungen → Chats → Chat-Backup → Sichern.\n" +
            "2. In Android Umzug exportieren und den Prüfbericht lesen.\n" +
            "3. Die ZIP auf USB-Stick, SD-Karte oder PC bringen.\n" +
            "4. Das alte Handy erst löschen, wenn auf dem neuen alles geprüft ist.",
        "WhatsApp: empfohlener Weg" to
            "Altes Handy: Einstellungen → Chats → Chats übertragen (QR-Code) und den Anweisungen folgen. Alternativ das Chat-Backup über Google verwenden.\n" +
            "Android Umzug selbst spielt keine Chats zurück.",
        "WhatsApp: Notweg über die ZIP (ohne Gewähr)" to
            "1. WhatsApp auf dem neuen Handy noch nicht einrichten.\n" +
            "2. ZIP entpacken (mit Passwort z. B. mit ZArchiver).\n" +
            "3. Aus Dateien/Android/media/ den Ordner com.whatsapp nach Android/media/ im Gerätespeicher kopieren. Für Business: com.whatsapp.w4b.\n" +
            "4. WhatsApp mit derselben Nummer einrichten und Wiederherstellen wählen.\n" +
            "Bei verschlüsseltem Backup brauchst du dessen Passwort oder Schlüssel. Liegt in der ZIP stattdessen ein Ordner Dateien/WhatsApp (ältere Handys), diesen direkt in den Gerätespeicher kopieren.",
        "Kontakte" to
            "Android Umzug auf dem neuen Handy installieren → Kontakte abgleichen → ZIP wählen.\n" +
            "Neue Kontakte werden angelegt, gleiche übersprungen. Bei Unterschieden wählst du selbst. Gelöscht wird nichts. Neue Kontakte liegen lokal auf dem Gerät.\n" +
            "Zum Nachsehen: Kontakte/kontakte.csv.",
        "Fotos und Dateien" to
            "ZIP entpacken und den Inhalt des Ordners Dateien in den Gerätespeicher kopieren.",
        "Töne und Hintergrund" to
            "Töne & Hintergrund übernehmen → ZIP wählen. Töne erst ab Android 10. Das Hintergrundbild ist nur dabei, wenn Android das Auslesen erlaubt hat.",
        "Wecker und Benachrichtigungen" to
            "Diese Einstellungen kann keine App auslesen. Vorher notieren oder Screenshots machen und auf dem neuen Handy selbst einstellen.",
        "Kalender und Listen" to
            "Kalender, Anrufliste und App-Liste liegen nur zum Nachschlagen in der ZIP. Termine am besten über das Google- oder Herstellerkonto synchronisieren.",
        "Von Hand einrichten" to
            "E-Mail-Konten, Passwörter, Startbildschirm und Ordner, Systemeinstellungen und App-Daten kann Android Umzug nicht übertragen. Dafür das Umzugstool des Herstellers (z. B. Samsung Smart Switch) oder das Google-Backup nutzen und den Rest selbst einrichten. Banking- und Authentifizierungs-Apps vorher nach Anleitung des Anbieters umziehen."
    )

    fun text(): String = "SO ZIEHST DU UM\r\n\r\n" +
        abschnitte.joinToString("\r\n\r\n") { (t, s) -> "== $t ==\r\n" + s.replace("\n", "\r\n") }
}
