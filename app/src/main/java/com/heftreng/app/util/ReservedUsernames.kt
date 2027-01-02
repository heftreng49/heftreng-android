package com.heftreng.app.util

/**
 * heftrengkurdi.com/{kullaniciadi} adresleri için ayrılmış sözcükler — sitenin kendi sayfalarıdır,
 * kullanıcı adı olarak alınamaz. NOT: web/src/lib/utils/reserved.ts ile AYNI liste olmalı.
 */
object ReservedUsernames {
    private val words = setOf(
        // sayfalar
        "feed", "login", "register", "compose", "notifications", "messages", "settings", "saved",
        "archived", "search", "people", "library", "blog", "serials", "kurdi", "yazar", "admin",
        "terms", "privacy", "about", "post", "profile", "music", "daily", "daily_word",
        // dosyalar / teknik
        "sitemap", "robots", "manifest", "favicon", "sw", "api", "static", "assets", "app", "_app",
        "well_known", "og_default", "icon", "apple", "build",
        // genel
        "me", "user", "users", "home", "explore", "help", "support", "contact", "www", "mail",
        "root", "null", "undefined", "heftreng", "heftrengkurdi", "official", "moderator",
    )

    fun isReserved(handle: String): Boolean = handle.trim().lowercase() in words

    /** Tek segmentli web adresi (heftrengkurdi.com/xxx) bir kullanıcı adı olabilir mi? */
    fun looksLikeHandle(segment: String): Boolean =
        Regex("^[a-z0-9_]{3,30}$").matches(segment) && !isReserved(segment)
}
