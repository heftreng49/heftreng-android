// Android MusicRepository.kt / MusicTrack karşılığı — gönderilerdeki müzik alanları.
// Firestore `feed` belgelerinde DÜZ alanlar olarak saklanır (Android ile birebir aynı):
//   musicProvider, musicTrackId, musicTitle, musicArtist, musicCover,
//   musicPreviewUrl, musicStartMs, musicDurMs

export type MusicProvider = 'itunes' | 'deezer' | 'audius' | 'sound';

export interface MusicTrack {
  provider:   MusicProvider;
  trackId:    string;
  title:      string;
  artist:     string;
  coverUrl:   string;
  previewUrl: string;
  startMs:    number;   // seçilen kesitin başlangıcı
  durationMs: number;   // seçilen kesitin uzunluğu
  totalMs:    number;   // kaynağın toplam uzunluğu
}

export const MAX_CLIP_MS = 90_000;
export const PREVIEW_MS  = 30_000;
export const MIN_CLIP_MS = 5_000;

// Android SoundConfig.kt ile aynı Worker
export const WORKER_URL = 'https://heftreng-sounds.heftreng.workers.dev';

const PROVIDERS: MusicProvider[] = ['itunes', 'deezer', 'audius', 'sound'];

export const isFull   = (t: { provider: string }) => t.provider === 'audius' || t.provider === 'sound';
export const trackKey = (t: { provider: string; trackId: string }) => `${t.provider}:${t.trackId}`;

const TRUSTED_SUFFIX = ['.mzstatic.com', '.apple.com', '.dzcdn.net', '.deezer.com', '.audius.co'];

export function isTrustedUrl(raw: string): boolean {
  try {
    const u = new URL(raw);
    if (u.protocol !== 'https:') return false;
    const h = u.hostname.toLowerCase();
    if (h === new URL(WORKER_URL).hostname) return true;
    if (h === 'firebasestorage.googleapis.com' || h.endsWith('.firebasestorage.app')) return true;
    return TRUSTED_SUFFIX.some(s => h.endsWith(s));
  } catch { return false; }
}

export const audiusStreamUrl = (id: string) =>
  `https://api.audius.co/v1/tracks/${id}/stream?app_name=HeftReng`;

const clamp = (n: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, n));

// Android MusicRepository.sanitize() karşılığı: sağlayıcı/ID doğrula, süreleri sınırla,
// güvenilmeyen adresleri temizle. Geçersizse null.
export function sanitizeTrack(t: MusicTrack): MusicTrack | null {
  if (!PROVIDERS.includes(t.provider)) return null;
  const id = String(t.trackId ?? '');
  const full = isFull(t);
  if (!(full ? /^[A-Za-z0-9]{1,20}$/ : /^\d{1,20}$/).test(id)) return null;

  const total = Math.max(0, Math.floor(t.totalMs || 0));
  const maxLen = full ? MAX_CLIP_MS : PREVIEW_MS;
  let dur = Math.floor(t.durationMs || (full ? PREVIEW_MS : PREVIEW_MS));
  dur = clamp(dur, MIN_CLIP_MS, maxLen);
  if (total > 0) dur = Math.min(dur, total);
  let start = Math.max(0, Math.floor(t.startMs || 0));
  const cap = total > 0 ? total : (full ? 10 * 60_000 : PREVIEW_MS);
  if (start + dur > cap) start = Math.max(0, cap - dur);

  let preview = t.previewUrl ?? '';
  if (t.provider === 'audius') preview = audiusStreamUrl(id);
  else if (!isTrustedUrl(preview)) preview = '';
  if (!preview) return null;

  let cover = t.coverUrl ?? '';
  if (t.provider === 'sound') cover = '';
  else if (t.provider === 'audius') cover = cover.startsWith('https://') && cover.length < 400 ? cover : '';
  else if (!isTrustedUrl(cover)) cover = '';

  return {
    provider: t.provider, trackId: id,
    title:  String(t.title  ?? '').slice(0, 120),
    artist: String(t.artist ?? '').slice(0, 120),
    coverUrl: cover, previewUrl: preview,
    startMs: start, durationMs: dur, totalMs: total,
  };
}

// Firestore belgesi → MusicTrack (yoksa null)
export function trackFromPost(p: Record<string, any>): MusicTrack | null {
  const provider = p?.musicProvider as string | undefined;
  const trackId  = p?.musicTrackId  as string | undefined;
  if (!provider || !trackId) return null;
  const dur = Number(p.musicDurMs) || PREVIEW_MS;
  return {
    provider: provider as MusicProvider,
    trackId,
    title:      p.musicTitle      ?? '',
    artist:     p.musicArtist     ?? '',
    coverUrl:   p.musicCover      ?? '',
    previewUrl: p.musicPreviewUrl ?? '',
    startMs:    Number(p.musicStartMs) || 0,
    durationMs: dur,
    totalMs:    (Number(p.musicStartMs) || 0) + dur,
  };
}

// MusicTrack → feed belgesine yazılacak alanlar
export function trackToFields(t: MusicTrack | null | undefined): Record<string, string | number> {
  if (!t) return {};
  return {
    musicProvider:   t.provider,
    musicTrackId:    t.trackId,
    musicTitle:      t.title,
    musicArtist:     t.artist,
    musicCover:      t.coverUrl,
    musicPreviewUrl: t.previewUrl,
    musicStartMs:    t.startMs,
    musicDurMs:      t.durationMs,
  };
}

export const fmtTime = (ms: number) => {
  const s = Math.max(0, Math.round(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
};
