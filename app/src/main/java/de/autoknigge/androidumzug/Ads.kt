package de.autoknigge.androidumzug

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.appopen.AppOpenAd
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/**
 * Werbung nur in der App selbst (nie im Hintergrund): Banner am Fuß, Start-Anzeige einmal je App-Start,
 * native Anzeige während des Exports. Zuerst die Einwilligungsabfrage (UMP).
 * Die Anzeigen bekommen keine Daten aus Kontakten, Kalender, Anrufliste oder Dateien.
 */
object Ads {
    private var started = false
    private var openAdTried = false
    private var info: ConsentInformation? = null
    private var banner: AdView? = null
    private var nativeAd: NativeAd? = null
    private var loading = false

    /** Banner am Fuß und Einwilligung; die Start-Anzeige folgt, sobald Werbung erlaubt ist. */
    fun attach(a: Activity, container: LinearLayout) {
        val ad = AdView(a)
        ad.adUnitId = a.getString(R.string.ad_banner_id)
        val dm = a.resources.displayMetrics
        ad.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(a, (dm.widthPixels / dm.density).toInt()))
        container.addView(ad, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        banner = ad
        val ci = UserMessagingPlatform.getConsentInformation(a)
        info = ci
        ci.requestConsentInfoUpdate(a, ConsentRequestParameters.Builder().build(),
            { UserMessagingPlatform.loadAndShowConsentFormIfRequired(a) { start(a) } },
            { start(a) })
        start(a) // gespeicherte Einwilligung aus früheren Starts
    }

    /** Banner für Unterbildschirme (jeder Bildschirm hat seinen eigenen, die Einwilligung gilt app-weit). */
    fun subBanner(a: Activity, container: LinearLayout): AdView {
        val ad = AdView(a)
        ad.adUnitId = a.getString(R.string.ad_banner_id)
        val dm = a.resources.displayMetrics
        ad.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(a, (dm.widthPixels / dm.density).toInt()))
        container.addView(ad, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        if (UserMessagingPlatform.getConsentInformation(a).canRequestAds()) {
            if (!started) { started = true; MobileAds.initialize(a) }
            ad.loadAd(AdRequest.Builder().build())
        }
        return ad
    }

    private fun start(a: Activity) {
        if (info?.canRequestAds() != true) return
        if (!started) {
            started = true
            MobileAds.initialize(a)
        }
        banner?.let { if (!it.isLoading) it.loadAd(AdRequest.Builder().build()) }
        preloadInter(a)
        if (!openAdTried) { // Start-Anzeige nur einmal je App-Start
            openAdTried = true
            AppOpenAd.load(a, a.getString(R.string.ad_start_id), AdRequest.Builder().build(),
                object : AppOpenAd.AppOpenAdLoadCallback() {
                    override fun onAdLoaded(open: AppOpenAd) {
                        if (!a.isFinishing && !a.isDestroyed) open.show(a)
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) {}
                })
        }
    }

    private var inter: com.google.android.gms.ads.interstitial.InterstitialAd? = null
    private var interLoading = false
    private var lastInter = 0L

    /** Lädt die Zwischenanzeige im Voraus, damit sie nach dem Export sofort bereit ist. */
    fun preloadInter(a: Activity) {
        if (info?.canRequestAds() != true || inter != null || interLoading) return
        interLoading = true
        com.google.android.gms.ads.interstitial.InterstitialAd.load(a.applicationContext, a.getString(R.string.ad_inter_id),
            AdRequest.Builder().build(),
            object : com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: com.google.android.gms.ads.interstitial.InterstitialAd) { inter = ad; interLoading = false }
                override fun onAdFailedToLoad(error: LoadAdError) { interLoading = false }
            })
    }

    /** Nach einer fertigen Arbeit (Export, Sicherung): Zwischenanzeige, höchstens alle 3 Minuten. */
    fun showInterIfDue(a: Activity) {
        val ad = inter
        val now = android.os.SystemClock.elapsedRealtime()
        if (ad == null || a.isFinishing || a.isDestroyed || now - lastInter < 180_000L) { preloadInter(a); return }
        ad.fullScreenContentCallback = object : com.google.android.gms.ads.FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { inter = null; preloadInter(a) }
            override fun onAdFailedToShowFullScreenContent(e: com.google.android.gms.ads.AdError) { inter = null; preloadInter(a) }
        }
        lastInter = now
        inter = null
        ad.show(a)
    }

    /** Native Anzeige für die Wartezeit beim Export. Bleibt leer, wenn Werbung nicht erlaubt oder nicht verfügbar ist. */
    fun loadNative(a: Activity, container: LinearLayout) {
        if (info?.canRequestAds() != true || nativeAd != null || loading) return
        loading = true
        AdLoader.Builder(a, a.getString(R.string.ad_native_id))
            .forNativeAd { ad ->
                loading = false
                if (a.isDestroyed) { ad.destroy(); return@forNativeAd }
                nativeAd?.destroy()
                nativeAd = ad
                container.removeAllViews()
                container.addView(build(a, ad), LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
                container.visibility = View.VISIBLE
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) { loading = false; container.visibility = View.GONE }
            })
            .build().loadAd(AdRequest.Builder().build())
    }

    fun hideNative(container: LinearLayout) {
        container.visibility = View.GONE
        container.removeAllViews()
        nativeAd?.destroy()
        nativeAd = null
    }

    private fun build(a: Activity, ad: NativeAd): NativeAdView {
        fun dp(v: Int) = Ui.dp(a, v)
        val view = NativeAdView(a)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val badge = TextView(a).apply {
            text = "Anzeige"
            textSize = 11f
            setTextColor(Ui.ON_ACCENT)
            setBackgroundColor(Ui.ACCENT)
            setPadding(dp(6), dp(1), dp(6), dp(1))
        }
        col.addView(badge, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        val head = Ui.text(a, ad.headline ?: "", 16f, Ui.GOLD, true)
        col.addView(head, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(6) })
        view.headlineView = head
        val media = MediaView(a)
        col.addView(media, LinearLayout.LayoutParams(Ui.MATCH, dp(170)).apply { topMargin = dp(6) })
        view.mediaView = media
        ad.body?.let {
            val body = Ui.text(a, it, 13f, Ui.INK, false)
            col.addView(body, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(6) })
            view.bodyView = body
        }
        ad.callToAction?.let {
            val cta = Button(a).apply {
                text = it
                textSize = 14f
                isAllCaps = false
                isClickable = false // Klicks verarbeitet das Werbe-SDK
            }
            Ui.style3d(a, cta, false)
            col.addView(cta, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(8) })
            view.callToActionView = cta
        }
        view.addView(col)
        Ui.panel(a, view)
        view.setNativeAd(ad)
        return view
    }

    /** Werbe-Einstellungen erneut öffnen (Pflicht in der EU). */
    fun privacyOptions(a: Activity) {
        val ci = UserMessagingPlatform.getConsentInformation(a)
        if (ci.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED) {
            UserMessagingPlatform.showPrivacyOptionsForm(a) { }
        } else Toast.makeText(a, "Keine Werbe-Einstellungen nötig", Toast.LENGTH_SHORT).show()
    }

    fun destroy() {
        nativeAd?.destroy(); nativeAd = null
        banner?.destroy(); banner = null
    }
}
