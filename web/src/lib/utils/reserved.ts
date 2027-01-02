// heftrengkurdi.com/{kullaniciadi} adresleri için ayrılmış sözcükler.
// Bu adlar sitenin kendi sayfalarıdır; kullanıcı adı olarak alınamaz.
// NOT: Android'deki util/ReservedUsernames.kt ile AYNI liste olmalı.
export const RESERVED_USERNAMES = new Set<string>([
  // sayfalar
  'feed', 'login', 'register', 'compose', 'notifications', 'messages', 'settings', 'saved',
  'archived', 'search', 'people', 'library', 'blog', 'serials', 'kurdi', 'yazar', 'admin',
  'terms', 'privacy', 'about', 'post', 'profile', 'music', 'daily', 'daily_word',
  // dosyalar / teknik
  'sitemap', 'robots', 'manifest', 'favicon', 'sw', 'api', 'static', 'assets', 'app', '_app',
  'well_known', 'og_default', 'icon', 'apple', 'build',
  // genel
  'me', 'user', 'users', 'home', 'explore', 'help', 'support', 'contact', 'www', 'mail',
  'root', 'null', 'undefined', 'heftreng', 'heftrengkurdi', 'official', 'moderator',
]);

// Kullanıcı adı biçimi: küçük harf, rakam, alt çizgi; 3–20 karakter (Android ile aynı)
export const HANDLE_RE = /^[a-z0-9_]{3,30}$/;

export const isReservedUsername = (h: string) => RESERVED_USERNAMES.has(h.trim().toLowerCase());
export const isValidHandle = (h: string) => HANDLE_RE.test(h) && !isReservedUsername(h);

// Profil bağlantısı: geçerli kullanıcı adı varsa kısa adres (/ahmet), yoksa /profile/{uid}
export const profileHref = (username: string | undefined | null, uid: string) => {
  const h = (username ?? '').trim().toLowerCase();
  return isValidHandle(h) ? '/' + h : '/profile/' + uid;
};
