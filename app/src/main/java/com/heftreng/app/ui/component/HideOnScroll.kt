package com.heftreng.app.ui.component

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt

/**
 * Instagram mantığı: aşağı kaydırınca üst başlıklar yukarı kayıp kaybolur,
 * yukarı kaydırınca geri gelir. Kaydırmayı TÜKETMEZ, sadece izler.
 * Tek durum hem uygulama üst barını hem Feed sekme satırını aynı anda sürer.
 */
@Stable
class HideOnScrollState(private val limitPx: Float) {
    /** 0f = tamamen görünür, 1f = tamamen gizli */
    var fraction by mutableFloatStateOf(0f)
        private set

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // available.y < 0 → liste yukarı kayıyor (aşağı kaydırma) → gizle
            fraction = (fraction - available.y / limitPx).coerceIn(0f, 1f)
            return Offset.Zero
        }
    }

    fun show() { fraction = 0f }
}

/** Yüksekliği [HideOnScrollState.fraction] oranında küçülür, içerik yukarı kayar. */
fun Modifier.collapsibleHeader(state: HideOnScrollState): Modifier =
    this.clipToBounds().layout { measurable, constraints ->
        val p = measurable.measure(constraints)
        val h = (p.height * (1f - state.fraction)).roundToInt()
        layout(p.width, h) { p.placeRelative(0, h - p.height) }
    }

val LocalHideOnScroll = compositionLocalOf<HideOnScrollState?> { null }

/** Tam ekran akışlar (ders, oyun) yüzen alt barı geçici olarak gizler. */
object BottomBarController {
    var hidden by androidx.compose.runtime.mutableStateOf(false)
}

@androidx.compose.runtime.Composable
fun HideBottomBarWhileVisible() {
    androidx.compose.runtime.DisposableEffect(Unit) {
        BottomBarController.hidden = true
        onDispose { BottomBarController.hidden = false }
    }
}
