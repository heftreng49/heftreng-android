package com.heftreng.app.widget

import android.content.Context

/** Widget'ın gösterdiği veri — WidgetUpdateWorker yazar, HeftrengWidget okur. */
data class WidgetData(
    val word: String = "",
    val meaning: String = "",
    val wordDate: String = "",
    val streak: Int = 0,
    val xp: Int = 0,
    val doneToday: Boolean = false,
    val quote: String = "",
    val quoteAuthor: String = "",
    val quoteBook: String = "",
) {
    companion object {
        private const val PREFS = "heftreng_widget"

        fun load(ctx: Context): WidgetData {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastLesson = ctx.getSharedPreferences("kurdi_prefs", Context.MODE_PRIVATE)
                .getLong("last_lesson_ts", 0L)
            return WidgetData(
                word        = p.getString("word", "") ?: "",
                meaning     = p.getString("meaning", "") ?: "",
                wordDate    = p.getString("wordDate", "") ?: "",
                streak      = p.getInt("streak", 0),
                xp          = p.getInt("xp", 0),
                doneToday   = lastLesson > 0 && isSameDay(lastLesson, System.currentTimeMillis()),
                quote       = p.getString("quote", "") ?: "",
                quoteAuthor = p.getString("quoteAuthor", "") ?: "",
                quoteBook   = p.getString("quoteBook", "") ?: "",
            )
        }

        fun save(ctx: Context, d: WidgetData) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("word", d.word).putString("meaning", d.meaning)
                .putString("wordDate", d.wordDate)
                .putInt("streak", d.streak).putInt("xp", d.xp)
                .putString("quote", d.quote).putString("quoteAuthor", d.quoteAuthor)
                .putString("quoteBook", d.quoteBook)
                .apply()
        }

        private fun isSameDay(a: Long, b: Long): Boolean {
            val ca = java.util.Calendar.getInstance().apply { timeInMillis = a }
            val cb = java.util.Calendar.getInstance().apply { timeInMillis = b }
            return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) &&
                ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
        }
    }
}
