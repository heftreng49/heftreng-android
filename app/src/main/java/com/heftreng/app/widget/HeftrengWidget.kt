package com.heftreng.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.heftreng.app.MainActivity

/**
 * Tek widget: üstte seri (🔥) + XP, ortada günün Kürtçe kelimesi,
 * altta günün alıntısı ve "Derse başla" düğmesi.
 */
class HeftrengWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetData.load(context)
        provideContent { Content(context, data) }
    }

    private fun open(context: Context, action: String, route: String?): androidx.glance.action.Action {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = action // PendingIntent'lerin birbirine karışmaması için benzersiz action
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (route != null) putExtra("navigate_to", route)
        }
        return actionStartActivity(intent)
    }

    @androidx.compose.runtime.Composable
    private fun Content(context: Context, d: WidgetData) {
        val bg      = ColorProvider(Color(0xFF12131C))
        val card    = ColorProvider(Color(0xFF1C1E2C))
        val text    = ColorProvider(Color.White)
        val muted   = ColorProvider(Color(0xFF9AA0B8))
        val amber   = ColorProvider(Color(0xFFF59E0B))
        val accent  = ColorProvider(Color(0xFF6C8EFF))

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bg)
                .cornerRadius(24.dp)
                .padding(14.dp)
                .clickable(open(context, "widget.open", null)),
        ) {
            // ── Seri + XP ──
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "🔥 ${d.streak}",
                    style = TextStyle(color = amber, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(GlanceModifier.width(12.dp))
                Text("${d.xp} XP", style = TextStyle(color = muted, fontSize = 12.sp))
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "HEFTRENG",
                    style = TextStyle(color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                )
            }

            Spacer(GlanceModifier.height(10.dp))

            // ── Günün kelimesi ──
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(card)
                    .cornerRadius(16.dp)
                    .padding(12.dp)
                    .clickable(open(context, "widget.word", wordRoute(d))),
            ) {
                Text("Peyva Rojê · Günün Kelimesi", style = TextStyle(color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(4.dp))
                if (d.word.isNotBlank()) {
                    Text(d.word, style = TextStyle(color = text, fontSize = 22.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    if (d.meaning.isNotBlank())
                        Text(d.meaning, style = TextStyle(color = muted, fontSize = 13.sp), maxLines = 1)
                } else {
                    Text("Yükleniyor…", style = TextStyle(color = muted, fontSize = 13.sp))
                }
            }

            Spacer(GlanceModifier.height(10.dp))

            // ── Günün alıntısı ──
            if (d.quote.isNotBlank()) {
                Text(
                    "“${d.quote.trim()}”",
                    style = TextStyle(color = text, fontSize = 12.sp),
                    maxLines = 3,
                )
                val by = listOf(d.quoteAuthor, d.quoteBook).filter { it.isNotBlank() }.joinToString(" · ")
                if (by.isNotBlank())
                    Text("— $by", style = TextStyle(color = muted, fontSize = 10.sp), maxLines = 1)
            }

            Spacer(GlanceModifier.defaultWeight())

            // ── Derse başla ──
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(if (d.doneToday) ColorProvider(Color(0xFF059669)) else accent)
                    .cornerRadius(14.dp)
                    .padding(vertical = 9.dp)
                    .clickable(open(context, "widget.lesson", "kurdi")),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (d.doneToday) "Bugün tamamlandı ✓ Devam et" else "Derse başla",
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp, fontWeight = FontWeight.Bold),
                )
            }
        }
    }

    private fun wordRoute(d: WidgetData) = "daily_word/${d.wordDate}"
}
