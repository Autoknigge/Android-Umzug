package de.autoknigge.androidumzug

/** Umzugsanleitung: in der App und als Textdatei in jeder ZIP. */
object Anleitung {
    val abschnitte = listOf(
        "Vor dem Export (altes Handy)" to
            "1. In WhatsApp und WhatsApp Business: Einstellungen → Chats → Chat-Backup → Sichern.\n" +
            "2. In Android Umzug Größe prüfen, ggf. unter „Duplikate aufräumen“ den Weg „Nur beim Export weglassen“ wählen, exportieren und das Ergebnis der ZIP-Prüfung lesen.\n" +
            "3. Die ZIP auf USB-Stick oder SD-Karte (exFAT, nicht FAT32 bei über 4 GB) oder per Kabel auf den PC bringen. Sensible Daten nur mit ZIP-Passwort weitergeben.\n" +
            "4. Das alte Handy erst löschen, wenn auf dem neuen alles geprüft ist.",
        "WhatsApp: empfohlener Weg" to
            "Altes Handy: Einstellungen → Chats → Chats übertragen (QR-Code) und den Anweisungen folgen. Alternativ das Chat-Backup über Google verwenden.\n" +
            "Android Umzug selbst spielt keine Chats zurück.",
        "WhatsApp: Notweg über die ZIP (ohne Gewähr)" to
            "1. WhatsApp auf dem neuen Handy noch nicht einrichten. Bei mehreren ZIPs alle entpacken.\n" +
            "2. ZIP entpacken (mit Passwort z. B. mit ZArchiver).\n" +
            "3. Aus Dateien/Android/media/ den Ordner com.whatsapp nach Android/media/ im Gerätespeicher kopieren. Für Business: com.whatsapp.w4b.\n" +
            "4. WhatsApp mit derselben Nummer einrichten und Wiederherstellen wählen.\n" +
            "Bei verschlüsseltem Backup brauchst du dessen Passwort oder Schlüssel. Liegt in der ZIP stattdessen ein Ordner Dateien/WhatsApp (ältere Handys), diesen direkt in den Gerätespeicher kopieren.",
        "Kontakte" to
            "Android Umzug auf dem neuen Handy installieren → Kontakte abgleichen → ZIP wählen.\n" +
            "Erst Quellen und Zielkonto wählen. Neue Kontakte werden angelegt, gleiche übersprungen, bei Unterschieden oder möglichen Doppelten wählst du selbst. Gelöscht wird nichts.\n" +
            "Zum Nachsehen: Kontakte/kontakte.csv.",
        "Fotos und Dateien" to
            "Am einfachsten: Android Umzug auf dem neuen Handy → Fotos & Dateien wiederherstellen → ZIP wählen (bei mehreren ZIPs alle auf einmal). Es wird nichts überschrieben oder gelöscht.\n" +
            "Von Hand geht es auch: ZIP entpacken und den Inhalt des Ordners Dateien in den Gerätespeicher kopieren.",
        "Töne und Hintergrund" to
            "Töne & Hintergrund übernehmen → ZIP wählen. Töne erst ab Android 10. Das Hintergrundbild ist nur dabei, wenn Android das Auslesen erlaubt hat.",
        "Wecker und Benachrichtigungen" to
            "Diese Einstellungen kann keine App auslesen. Vorher notieren oder Screenshots machen und auf dem neuen Handy selbst einstellen.",
        "Kalender und Listen" to
            "Termine: Kalender wiederherstellen → ZIP wählen. Wer über ein Konto synchronisiert, braucht das nicht. Anrufliste, App-Liste und Bluetooth-Liste sind zum Nachschlagen.",
        "Apps, die du neu freischalten musst" to
            "Solange das alte Handy noch funktioniert:\n" +
            "• Authenticator- bzw. 2FA-Apps\n" +
            "• Banking- und TAN-Apps\n" +
            "• ELSTER: ElsterSecure auf dem neuen Gerät neu verknüpfen; eine vorhandene Zertifikatsdatei sicher aufbewahren und mitnehmen\n" +
            "• Krankenversicherung (privat oder gesetzlich) und andere Versicherungs-Apps: Zugang bzw. Gerät neu registrieren, Belege vorher prüfen\n" +
            "• eSIM (Anbieter fragen), Messenger wie Signal oder Threema, Passwörter und Passkeys, Smartwatch",
        "Kontrolle" to
            "Vergleich: Was ist angekommen? → alle ZIPs wählen. Fehlendes wird aufgelistet.",
        "Von Hand einrichten" to
            "E-Mail-Konten, Passwörter, Startbildschirm und Ordner, Systemeinstellungen und App-Daten kann Android Umzug nicht übertragen. Dafür das Umzugstool des Herstellers (z. B. Samsung Smart Switch) oder das Google-Backup nutzen und den Rest selbst einrichten. Banking- und Authentifizierungs-Apps vorher nach Anleitung des Anbieters umziehen."
    )

    fun text(): String = "SO ZIEHST DU UM\r\n\r\n" +
        abschnitte.joinToString("\r\n\r\n") { (t, s) -> "== $t ==\r\n" + s.replace("\n", "\r\n") }
}
