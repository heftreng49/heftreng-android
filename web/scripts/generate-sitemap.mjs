// sitemap.xml üretici — her web derlemesinden önce çalışır (GitHub Actions: "Generate sitemap").
// Kaynaklar: Firestore REST (kullanıcılar, gönderiler, Kurdî dersleri), Supabase REST (kütüphane), Blogger API.
// Her kaynak bağımsızdır; biri başarısız olursa sitemap diğerleriyle yine üretilir, derleme bozulmaz.
import { writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const SITE    = 'https://heftrengkurdi.com';
const PROJECT = process.env.VITE_FIREBASE_PROJECT_ID || 'bloggerheftreng';
const FB_KEY  = process.env.VITE_FIREBASE_API_KEY || '';
const SB_URL  = (process.env.VITE_SUPABASE_URL || '').replace(/\/$/, '');
const SB_KEY  = process.env.VITE_SUPABASE_ANON_KEY || '';
const BLOG_ID = process.env.VITE_BLOGGER_BLOG_ID || '';
const BLOG_KEY = process.env.VITE_BLOGGER_API_KEY || '';
const MAX_POSTS = 2000;

// web/src/lib/utils/reserved.ts ile aynı liste
const RESERVED = new Set(['feed','login','register','compose','notifications','messages','settings','saved','archived','search','people','library','blog','serials','kurdi','yazar','admin','terms','privacy','about','post','profile','music','daily','daily_word','sitemap','robots','manifest','favicon','sw','api','static','assets','app','_app','well_known','og_default','icon','apple','build','me','user','users','home','explore','help','support','contact','www','mail','root','null','undefined','heftreng','heftrengkurdi','official','moderator']);
const HANDLE_RE = /^[a-z0-9_]{3,30}$/;

const urls = new Map();   // loc -> { lastmod, changefreq, priority }
const add = (path, { lastmod, changefreq = 'weekly', priority = '0.5' } = {}) =>
  urls.set(SITE + path, { lastmod: lastmod ? String(lastmod).slice(0, 10) : '', changefreq, priority });

const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

async function listDocs(col, fields, { orderBy = '', max = 5000 } = {}) {
  const out = [];
  let token = '';
  while (out.length < max) {
    const u = new URL(`https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents/${col}`);
    u.searchParams.set('pageSize', '300');
    for (const f of fields) u.searchParams.append('mask.fieldPaths', f);
    if (orderBy) u.searchParams.set('orderBy', orderBy);
    if (token) u.searchParams.set('pageToken', token);
    if (FB_KEY) u.searchParams.set('key', FB_KEY);
    const r = await fetch(u);
    if (!r.ok) throw new Error(`${col}: HTTP ${r.status}`);
    const j = await r.json();
    out.push(...(j.documents ?? []));
    token = j.nextPageToken;
    if (!token) break;
  }
  return out.slice(0, max);
}
const fv = (d, k) => d.fields?.[k];
const idOf = (d) => d.name.split('/').pop();

async function safe(label, fn) {
  try { const n = await fn(); console.log(`sitemap: ${label} ✓ ${n ?? ''}`); }
  catch (e) { console.warn(`sitemap: ${label} atlandı — ${e.message}`); }
}

// ── Sabit sayfalar ──────────────────────────────────────────────────────────
add('/',         { changefreq: 'daily',   priority: '1.0' });
add('/feed',     { changefreq: 'hourly',  priority: '0.9' });
add('/library',  { changefreq: 'daily',   priority: '0.8' });
add('/kurdi',    { changefreq: 'weekly',  priority: '0.8' });
add('/blog',     { changefreq: 'daily',   priority: '0.7' });
add('/serials',  { changefreq: 'daily',   priority: '0.7' });
add('/people',   { changefreq: 'daily',   priority: '0.6' });
add('/about',    { changefreq: 'monthly', priority: '0.4' });
add('/terms',    { changefreq: 'yearly',  priority: '0.2' });
add('/privacy',  { changefreq: 'yearly',  priority: '0.2' });

// ── Profiller: heftrengkurdi.com/{kullaniciadi} (gizli hesaplar hariç) ──────
await safe('profiller', async () => {
  const docs = await listDocs('users', ['username', 'isPrivate'], { max: 20000 });
  let n = 0;
  for (const d of docs) {
    const h = (fv(d, 'username')?.stringValue ?? '').trim().toLowerCase();
    if (fv(d, 'isPrivate')?.booleanValue) continue;
    if (!HANDLE_RE.test(h) || RESERVED.has(h)) continue;
    add('/' + h, { changefreq: 'weekly', priority: '0.6' }); n++;
  }
  return n;
});

// ── Gönderiler (herkese açık, kaldırılmamış, içeriği olan son 2000) ─────────
await safe('gönderiler', async () => {
  const docs = await listDocs('feed', ['visibility', 'moderationStatus', 'ts', 'text', 'title', 'quoteText'],
    { orderBy: 'ts desc', max: MAX_POSTS });
  let n = 0;
  for (const d of docs) {
    const vis = fv(d, 'visibility')?.stringValue ?? 'public';
    if (vis !== 'public' && vis !== '') continue;
    if ((fv(d, 'moderationStatus')?.stringValue ?? '') === 'removed') continue;
    const len = (fv(d, 'text')?.stringValue ?? '').length + (fv(d, 'title')?.stringValue ?? '').length
              + (fv(d, 'quoteText')?.stringValue ?? '').length;
    if (len < 20) continue;
    add('/post/' + idOf(d), { lastmod: fv(d, 'ts')?.timestampValue, changefreq: 'monthly', priority: '0.5' }); n++;
  }
  return n;
});

// ── Kurdî dersleri ve dilbilgisi ────────────────────────────────────────────
await safe('kurdî dersleri', async () => {
  const lessons = await listDocs('kf_lessons', ['order'], { max: 500 });
  lessons.forEach(d => add('/kurdi/lesson/' + idOf(d), { changefreq: 'monthly', priority: '0.6' }));
  const rules = await listDocs('kf_grammar', ['order'], { max: 500 });
  rules.forEach(d => add('/kurdi/grammar/' + idOf(d), { changefreq: 'monthly', priority: '0.6' }));
  return lessons.length + rules.length;
});

// ── Kütüphane (Supabase REST) ───────────────────────────────────────────────
async function sbList(table, select, limit = 5000) {
  if (!SB_URL || !SB_KEY) throw new Error('Supabase ayarı yok');
  const r = await fetch(`${SB_URL}/rest/v1/${table}?select=${select}&limit=${limit}`, {
    headers: { apikey: SB_KEY, Authorization: `Bearer ${SB_KEY}` },
  });
  if (!r.ok) throw new Error(`${table}: HTTP ${r.status}`);
  return r.json();
}
await safe('kütüphane', async () => {
  const books = await sbList('library_books', 'id');
  books.forEach(b => add('/library/book/' + b.id, { changefreq: 'monthly', priority: '0.7' }));
  const authors = await sbList('authors', 'id');
  authors.forEach(a => add('/library/author/' + a.id, { changefreq: 'monthly', priority: '0.6' }));
  return books.length + authors.length;
});

// ── Blog (Blogger API) ──────────────────────────────────────────────────────
await safe('blog', async () => {
  if (!BLOG_ID || !BLOG_KEY) throw new Error('Blogger ayarı yok');
  let token = '', n = 0;
  do {
    const u = new URL(`https://www.googleapis.com/blogger/v3/blogs/${BLOG_ID}/posts`);
    u.searchParams.set('key', BLOG_KEY); u.searchParams.set('maxResults', '500');
    u.searchParams.set('fetchBodies', 'false'); u.searchParams.set('fields', 'nextPageToken,items(id,updated)');
    if (token) u.searchParams.set('pageToken', token);
    const r = await fetch(u);
    if (!r.ok) throw new Error('HTTP ' + r.status);
    const j = await r.json();
    (j.items ?? []).forEach(p => { add('/blog/' + p.id, { lastmod: p.updated, changefreq: 'monthly', priority: '0.6' }); n++; });
    token = j.nextPageToken ?? '';
  } while (token);
  return n;
});

// ── Yaz ─────────────────────────────────────────────────────────────────────
const body = [...urls.entries()].slice(0, 50000).map(([loc, m]) =>
  `  <url>\n    <loc>${esc(loc)}</loc>\n` +
  (m.lastmod ? `    <lastmod>${m.lastmod}</lastmod>\n` : '') +
  `    <changefreq>${m.changefreq}</changefreq>\n    <priority>${m.priority}</priority>\n  </url>`
).join('\n');
const xml = `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${body}\n</urlset>\n`;

const out = join(dirname(fileURLToPath(import.meta.url)), '..', 'static', 'sitemap.xml');
writeFileSync(out, xml);
console.log(`sitemap: ${urls.size} adres yazıldı → ${out}`);
