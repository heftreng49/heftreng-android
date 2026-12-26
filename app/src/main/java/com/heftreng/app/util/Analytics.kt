package com.heftreng.app.util

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.heftreng.app.BuildConfig
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Çökme raporu + kullanım analizi — tek giriş noktası.
 *
 * GİZLİLİK
 *  - Veriler sadece Firebase Console'da görünür; Firebase projesinin üyeleri (sen)
 *    dışında kimse göremez. Uygulama içinde herkese açık bir istatistik ekranı yok.
 *  - Kullanıcı kimliği olarak yalnızca Firebase uid (rastgele dizi) gönderilir.
 *    E-posta, ad, kullanıcı adı, gönderi/mesaj metni ASLA gönderilmez.
 *  - Analytics, kullanıcı onayı (UMP) netleşene kadar KAPALI; onay yoksa kapalı kalır.
 *    Manifest'te varsayılan kapalı + her açılışta [setCollectionEnabled] ile yeniden karar verilir.
 *  - Debug build'lerde hiçbir şey gönderilmez.
 *
 * Etkinlik adları snake_case, en fazla 40 karakter; parametre değerleri 100 karaktere kırpılır.
 */
object Analytics {

    private const val TAG = "Analytics"

    @Volatile private var analytics: FirebaseAnalytics? = null
    @Volatile private var crashlytics: FirebaseCrashlytics? = null

    /** Firebase başlatıldıktan sonra Application.onCreate'ten çağrılır. */
    fun init(context: Context) {
        try {
            val app = context.applicationContext
            crashlytics = FirebaseCrashlytics.getInstance().also {
                it.setCrashlyticsCollectionEnabled(!BuildConfig.DEBUG)
            }
            analytics = FirebaseAnalytics.getInstance(app)
            // Kullanıcı girişi/çıkışı → rapor ve olaylar aynı (rastgele) uid ile eşleşsin
            FirebaseAuth.getInstance().addAuthStateListener { setUser(it.currentUser?.uid) }
        } catch (e: Exception) {
            Log.w(TAG, "Analytics başlatılamadı: ${e.message}")
        }
    }

    /** UMP onayı netleşince true; onay yoksa/belirsizse false. */
    fun setCollectionEnabled(enabled: Boolean) {
        try {
            analytics?.setAnalyticsCollectionEnabled(enabled && !BuildConfig.DEBUG)
        } catch (e: Exception) {
            Log.w(TAG, "setCollectionEnabled hatası: ${e.message}")
        }
    }

    private fun setUser(uid: String?) {
        try {
            analytics?.setUserId(uid)
            crashlytics?.setUserId(uid ?: "")
        } catch (_: Exception) {}
    }

    /** Özel olay: Analytics.event("post_created", "kind" to "image") */
    fun event(name: String, vararg params: Pair<String, Any?>) {
        val fa = analytics ?: return
        try {
            val b = Bundle()
            for ((k, v) in params) {
                when (v) {
                    null       -> Unit
                    is Int     -> b.putLong(k, v.toLong())
                    is Long    -> b.putLong(k, v)
                    is Double  -> b.putDouble(k, v)
                    is Float   -> b.putDouble(k, v.toDouble())
                    else       -> b.putString(k, v.toString().take(100))
                }
            }
            fa.logEvent(name.take(40), b)
        } catch (e: Exception) {
            Log.w(TAG, "event hatası: ${e.message}")
        }
    }

    /** Ekran görüntüleme — rota kalıbı (ör. "post/{postId}"), gerçek id içermez. */
    fun screen(route: String?) {
        if (route.isNullOrBlank()) return
        event(
            FirebaseAnalytics.Event.SCREEN_VIEW,
            FirebaseAnalytics.Param.SCREEN_NAME to route,
            FirebaseAnalytics.Param.SCREEN_CLASS to "Compose",
        )
    }

    /**
     * Yutulan (catch edilip sessizce geçilen) hataları Crashlytics'e "fatal olmayan"
     * olarak gönderir. Kod tabanındaki eski printStackTrace() çağrıları buna çevrildi.
     * İptal ve olağan ağ kopmaları gürültü yapmasın diye elenir.
     */
    fun recordError(t: Throwable, where: String? = null) {
        if (t is CancellationException ||
            t is UnknownHostException ||
            t is SocketTimeoutException ||
            t is ConnectException
        ) return

        Log.w(TAG, "${where ?: "hata"}: ${t.javaClass.simpleName}: ${t.message}")
        if (BuildConfig.DEBUG) t.printStackTrace()
        try {
            crashlytics?.let { c ->
                if (where != null) c.setCustomKey("where", where)
                c.recordException(t)
            }
        } catch (_: Exception) {}
    }
}
