package com.heftreng.app.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.heftreng.app.ui.theme.HeftSurface
import com.heftreng.app.ui.theme.Muted
import com.heftreng.app.ui.theme.OnBackground
import com.heftreng.app.utils.ShareTarget
import com.heftreng.app.utils.shareBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Alıntı kartı tasarımları — Instagram hikâyesi / gönderisi için görsel üretir. */
private data class QuoteStyle(
    val nameTr: String,
    val nameKu: String,
    val bg: List<Color>,
    val text: Color,
    val accent: Color,
    val muted: Color,
)

private val quoteStyles = listOf(
    QuoteStyle("Gece",   "Şev",   listOf(Color(0xFF0F172A), Color(0xFF1E1B4B)), Color.White,            Color(0xFFF59E0B), Color(0xFFB6B9D6)),
    QuoteStyle("Kâğıt",  "Kaxez", listOf(Color(0xFFF5EFE0), Color(0xFFEADFC6)), Color(0xFF2B2118),      Color(0xFF8B5E34), Color(0xFF7A6A55)),
    QuoteStyle("Şafak",  "Berbang", listOf(Color(0xFFFF7A59), Color(0xFF8E2DE2)), Color.White,          Color(0xFFFFE08A), Color(0xFFF3DDF7)),
    QuoteStyle("Orman",  "Daristan", listOf(Color(0xFF0B3D2E), Color(0xFF1B5E20)), Color(0xFFF1F8E9),   Color(0xFFC5E1A5), Color(0xFFA5C9A0)),
)

@Composable
private fun QuoteArt(
    quote: String,
    author: String,
    book: String,
    style: QuoteStyle,
    story: Boolean,
    modifier: Modifier = Modifier,
) {
    val len = quote.length
    val fontSize = when {
        len < 80  -> 24.sp
        len < 160 -> 20.sp
        len < 280 -> 17.sp
        len < 420 -> 15.sp
        else      -> 13.sp
    }
    Box(
        modifier = modifier
            .background(Brush.linearGradient(style.bg)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 26.dp, vertical = if (story) 64.dp else 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.weight(1f))
            Text(
                "“",
                color = style.accent,
                fontSize = 64.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                lineHeight = 40.sp,
            )
            Text(
                quote.trim(),
                color = style.text,
                fontSize = fontSize,
                lineHeight = fontSize * 1.45f,
                fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
                maxLines = 16,
            )
            Spacer(Modifier.height(18.dp))
            Box(Modifier.width(36.dp).height(2.dp).background(style.accent))
            Spacer(Modifier.height(12.dp))
            if (author.isNotBlank()) {
                Text(
                    author.uppercase(),
                    color = style.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    textAlign = TextAlign.Center,
                )
            }
            if (book.isNotBlank()) {
                Text(
                    book,
                    color = style.muted,
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "HEFTRENG",
                color = style.muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
            )
        }
    }
}

@Composable
fun QuoteCardDialog(
    quote: String,
    author: String,
    book: String,
    language: String = "tr",
    onDismiss: () -> Unit,
) {
    val ku = language == "ku"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()
    var styleIdx by remember { mutableStateOf(0) }
    var story by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    fun share(target: ShareTarget) {
        if (busy) return
        busy = true
        scope.launch {
            delay(120)
            val bmp: Bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
                .copy(Bitmap.Config.ARGB_8888, false)
            shareBitmap(context, bmp, target)
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = HeftSurface,
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (ku) "Karta Gotinê" else "Alıntı Kartı",
                        color = OnBackground, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, null, tint = Muted) }
                }
                Spacer(Modifier.height(8.dp))

                // Biçim seçimi
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(true to (if (ku) "Çîrok 9:16" else "Hikâye 9:16"), false to (if (ku) "Çargoşe 1:1" else "Kare 1:1"))
                        .forEach { (isStory, label) ->
                            FilterChip(
                                selected = story == isStory,
                                onClick = { story = isStory },
                                label = { Text(label, fontSize = 12.sp) },
                            )
                        }
                }
                Spacer(Modifier.height(10.dp))

                // Önizleme = paylaşılan görselin kendisi
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (story) 0.62f else 0.9f)
                        .aspectRatio(if (story) 9f / 16f else 1f)
                        .clip(RoundedCornerShape(14.dp))
                        .drawWithContent {
                            graphicsLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(graphicsLayer)
                        },
                ) {
                    QuoteArt(quote, author, book, quoteStyles[styleIdx], story, Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(14.dp))

                // Tasarım seçimi
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    quoteStyles.forEachIndexed { i, st ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(st.bg))
                                    .border(
                                        if (styleIdx == i) 2.5.dp else 1.dp,
                                        if (styleIdx == i) st.accent else Muted.copy(alpha = 0.4f),
                                        CircleShape,
                                    )
                                    .clickable { styleIdx = i },
                            )
                            Text(if (ku) st.nameKu else st.nameTr, color = Muted, fontSize = 10.sp,
                                modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { share(ShareTarget.INSTAGRAM) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C), contentColor = Color.White),
                    ) { Text("Instagram", fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = { share(ShareTarget.ANY) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Default.IosShare, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (ku) "Yên din" else "Diğer", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
