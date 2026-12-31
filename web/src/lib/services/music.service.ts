// Android MusicRepository.search() karşılığı: iTunes + Deezer + Audius + kullanıcı sesleri.
// Tarayıcıda CORS olduğu için iTunes ve Deezer JSONP ile çağrılır, Audius doğrudan fetch ile.
import { sanitizeTrack, type MusicTrack } from '$lib/models/music';
import { searchSounds, soundToTrack } from './sound.service';

let jsonpSeq = 0;
function jsonp<T>(url: string, timeoutMs = 7000): Promise<T> {
  return new Promise((resolve, reject) => {
    const cb = `__hr_jsonp_${Date.now()}_${jsonpSeq++}`;
    const s  = document.createElement('script');
    const done = () => { delete (window as any)[cb]; s.remove(); clearTimeout(timer); };
    const timer = setTimeout(() => { done(); reject(new Error('timeout')); }, timeoutMs);
    (window as any)[cb] = (data: T) => { done(); resolve(data); };
    s.onerror = () => { done(); reject(new Error('jsonp')); };
    s.src = url + (url.includes('?') ? '&' : '?') + 'callback=' + cb;
    document.head.appendChild(s);
  });
}

const bigArt = (u?: string) => (u ?? '').replace('100x100bb', '300x300bb');

async function searchItunes(q: string): Promise<MusicTrack[]> {
  const r = await jsonp<any>(`https://itunes.apple.com/search?media=music&entity=song&limit=15&term=${encodeURIComponent(q)}`);
  return (r.results ?? []).filter((x: any) => x.previewUrl && x.trackId).map((x: any): MusicTrack => ({
    provider: 'itunes', trackId: String(x.trackId),
    title: x.trackName ?? '', artist: x.artistName ?? '',
    coverUrl: bigArt(x.artworkUrl100), previewUrl: x.previewUrl,
    startMs: 0, durationMs: 30_000, totalMs: 30_000,
  }));
}

async function searchDeezer(q: string): Promise<MusicTrack[]> {
  // Deezer JSONP: output=jsonp&callback=...
  const r = await jsonp<any>(`https://api.deezer.com/search?limit=15&output=jsonp&q=${encodeURIComponent(q)}`);
  return (r.data ?? []).filter((x: any) => x.preview && x.id).map((x: any): MusicTrack => ({
    provider: 'deezer', trackId: String(x.id),
    title: x.title ?? '', artist: x.artist?.name ?? '',
    coverUrl: x.album?.cover_medium ?? '', previewUrl: x.preview,
    startMs: 0, durationMs: 30_000, totalMs: 30_000,
  }));
}

async function searchAudius(q: string): Promise<MusicTrack[]> {
  const ctl = new AbortController();
  const timer = setTimeout(() => ctl.abort(), 7000);
  try {
    const res = await fetch(
      `https://api.audius.co/v1/tracks/search?limit=15&app_name=HeftReng&query=${encodeURIComponent(q)}`,
      { signal: ctl.signal });
    const j = await res.json();
    return (j.data ?? []).filter((x: any) => x.id && x.is_streamable !== false).map((x: any): MusicTrack => ({
      provider: 'audius', trackId: String(x.id),
      title: x.title ?? '', artist: x.user?.name ?? '',
      coverUrl: x.artwork?.['150x150'] ?? '',
      previewUrl: '',                                   // sanitize() akış adresini üretir
      startMs: 0, durationMs: 30_000, totalMs: Math.round((x.duration ?? 0) * 1000),
    }));
  } finally { clearTimeout(timer); }
}

// Dört kaynağı paralel ara, sırayla serpiştir, tekrarları ele, 50'ye kes.
export async function searchTracks(q: string): Promise<MusicTrack[]> {
  const term = q.trim();
  if (term.length < 2) return [];
  const safe = async (p: Promise<MusicTrack[]>) => { try { return await p; } catch { return [] as MusicTrack[]; } };
  const [sounds, itunes, deezer, audius] = await Promise.all([
    safe(searchSounds(term).then(l => l.map(soundToTrack))),
    safe(searchItunes(term)),
    safe(searchDeezer(term)),
    safe(searchAudius(term)),
  ]);
  const lists = [sounds, audius, itunes, deezer];
  const out: MusicTrack[] = [];
  const seen = new Set<string>();
  for (let i = 0; out.length < 50 && lists.some(l => i < l.length); i++) {
    for (const l of lists) {
      const raw = l[i];
      if (!raw) continue;
      const t = sanitizeTrack(raw);
      if (!t) continue;
      const k = `${t.title.toLowerCase()}|${t.artist.toLowerCase()}`;
      if (seen.has(k)) continue;
      seen.add(k);
      out.push(t);
    }
  }
  return out;
}
