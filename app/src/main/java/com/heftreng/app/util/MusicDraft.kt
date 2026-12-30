package com.heftreng.app.util

import kotlinx.coroutines.flow.MutableStateFlow

/** "Bu sesi kullan" ile ses sayfasından akışa taşınan, yeni gönderide kullanılacak parça. */
object MusicDraft {
    val pending = MutableStateFlow<MusicTrack?>(null)
}
