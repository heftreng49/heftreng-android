package com.heftreng.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.heftreng.app.data.repository.LibraryRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Widget verisini (günün kelimesi, seri, alıntı) çeker ve widget'ı yeniler. */
class WidgetUpdateWorker(
    private val ctx: Context,
    params: WorkerParameters,
) : CoroutineWorker(ctx, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun libraryRepository(): LibraryRepository }

    companion object {
        private const val PERIODIC = "heftreng_widget_periodic"
        private const val ONCE     = "heftreng_widget_once"
        private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(3, TimeUnit.HOURS)
                .setConstraints(net).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun refreshNow(context: Context) {
            val req = OneTimeWorkRequestBuilder<WidgetUpdateWorker>().setConstraints(net)
                .setInitialDelay(5, TimeUnit.SECONDS).build() // ders sonrası Firestore yazımı bitsin
            WorkManager.getInstance(context)
                .enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, req)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }

    override suspend fun doWork(): Result {
        var d = WidgetData.load(ctx)
        val fs = FirebaseFirestore.getInstance()

        // 1) Günün kelimesi (bugün yoksa en son doküman)
        try {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            var doc = fs.collection("daily_word").document(today).get().await()
            if (!doc.exists()) {
                doc = fs.collection("daily_word").get().await().documents
                    .filter { it.id.matches(Regex("""\d{4}-\d{2}-\d{2}""")) }
                    .maxByOrNull { it.id } ?: doc
            }
            if (doc.exists()) {
                @Suppress("UNCHECKED_CAST")
                val list = doc.get("words") as? List<Map<String, String>>
                val first = list?.firstOrNull()
                val w = first?.get("word") ?: doc.getString("word") ?: ""
                val m = first?.get("meaning_tr") ?: doc.getString("meaning_tr") ?: ""
                if (w.isNotBlank()) d = d.copy(word = w, meaning = m, wordDate = doc.id)
            }
        } catch (_: Exception) { /* eski veri kalsın */ }

        // 2) Seri + XP
        try {
            val uid = FirebaseAuth.getInstance().currentUser?.uid
            if (uid != null) {
                val u = fs.collection("users").document(uid).get().await()
                d = d.copy(
                    streak = maxOf((u.getLong("kf_streak") ?: 0L), (u.getLong("streak") ?: 0L)).toInt(),
                    xp     = (u.getLong("kf_xp") ?: u.getLong("xp") ?: 0L).toInt(),
                )
            }
        } catch (_: Exception) { }

        // 3) Günün alıntısı (son aktif alıntılardan rastgele biri)
        try {
            val repo = EntryPointAccessors.fromApplication(ctx, Deps::class.java).libraryRepository()
            val q = repo.getRecentQuotes(limit = 30)
                .filter { it.text.isNotBlank() && it.text.length <= 220 }
                .randomOrNull()
            if (q != null) d = d.copy(quote = q.text, quoteAuthor = q.authorName, quoteBook = q.bookTitle)
        } catch (_: Exception) { }

        WidgetData.save(ctx, d)
        HeftrengWidget().updateAll(ctx)
        return Result.success()
    }
}
