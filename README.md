# Heft Reng Kurdî

Kürtçe edebiyat, kitap/alıntı paylaşımı ve Kürtçe dil öğrenimi platformu.
Web: **https://heftrengkurdi.com** · Android: `com.heftreng.app`

## Klasör yapısı

| Klasör / dosya | Ne işe yarar |
|---|---|
| `app/` | Android uygulaması (Kotlin, Jetpack Compose, Hilt, Media3) |
| `web/` | Web sitesi (SvelteKit 5, statik derleme; Render'da yayınlanır) |
| `web/scripts/` | Derleme öncesi araçlar (ör. `generate-sitemap.mjs`) |
| `functions/` | Firebase Cloud Functions |
| `r2-worker/` | Cloudflare Worker: kullanıcı seslerini R2'ye yükler/çalar |
| `scripts/` | Supabase SQL dosyaları ve taşıma betikleri |
| `public/` | Firebase Hosting (bildirim service worker'ı) |
| `docs/` | Planlar ve kurulum notları |
| `tools/` | Eski yardımcı betikler (Termux/Codespaces kurulumu) |
| `firestore.rules`, `storage.rules`, `firestore.indexes.json`, `firebase.json` | Firebase yapılandırması |
| `fix-*.js`, `delete-anonymous-users.js` | GitHub Actions bakım betikleri (elle çalıştırılır) |
| `.github/workflows/` | CI: Android Build, Web Deploy, Firebase Deploy, Rules Test, bakım işleri |

## Altyapı

- **Veri:** Firebase (Auth, Firestore, Cloud Messaging) + Supabase (sosyal veriler, kütüphane)
- **Ses dosyaları:** Cloudflare R2, Worker üzerinden
- **Web yayını:** GitHub Actions → `web/build` commit'lenir → Render deploy hook

## Yayına alma

- `main`'e push edilince **Android Build** derlenir.
- `web/**` değişince **Web Deploy** çalışır (sitemap üretir, derler, Render'a gönderir).
- `firestore.rules` / `storage.rules` / `firestore.indexes.json` değişince **Firebase Deploy** tetiklenir.

## Gerekli GitHub secret'ları (özet)

`GOOGLE_SERVICES_JSON`, `FIREBASE_SERVICE_ACCOUNT`, `FIREBASE_API_KEY`, `FIREBASE_AUTH_DOMAIN`,
`FIREBASE_PROJECT_ID`, `FIREBASE_STORAGE_BUCKET`, `FIREBASE_MESSAGING_SENDER_ID`, `FIREBASE_APP_ID`,
`SUPABASE_URL`, `SUPABASE_ANON_KEY`, `RENDER_DEPLOY_HOOK` (+ isteğe bağlı `BLOGGER_BLOG_ID`, `BLOGGER_API_KEY`).
