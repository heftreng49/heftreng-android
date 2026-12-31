// Android MusicPlayerManager karşılığı: tek bir <audio> öğesi, tek anda tek ses.
// Her bileşen kendi "instance key"ine göre durumu filtreler (post:<id>, pick:<key>, detail:<key>, local).
import { writable, get } from 'svelte/store';
import { audiusStreamUrl, isFull, type MusicTrack } from '$lib/models/music';

export interface PlayState {
  key:      string | null;
  playing:  boolean;
  loading:  boolean;
  progress: number;   // 0..1 (kesit içinde)
  failed:   boolean;
}
const IDLE: PlayState = { key: null, playing: false, loading: false, progress: 0, failed: false };
export const playState = writable<PlayState>(IDLE);

// Hazırlanan ses → "Bu sesi kullan" ile oluşturma ekranına taşınır
export const musicDraft = writable<MusicTrack | null>(null);

let audio: HTMLAudioElement | null = null;
let current: { key: string; track: MusicTrack } | null = null;
let retried = false;

function el(): HTMLAudioElement {
  if (audio) return audio;
  audio = new Audio();
  audio.preload = 'auto';
  audio.addEventListener('timeupdate', onTime);
  audio.addEventListener('playing',    () => set({ playing: true,  loading: false, failed: false }));
  audio.addEventListener('pause',      () => { if (current) set({ playing: false }); });
  audio.addEventListener('waiting',    () => set({ loading: true }));
  audio.addEventListener('canplay',    () => set({ loading: false }));
  audio.addEventListener('ended',      () => stop());
  audio.addEventListener('error',      onError);
  return audio;
}

function set(patch: Partial<PlayState>) {
  playState.update(s => (current && s.key === current.key ? { ...s, ...patch } : s));
}

function onTime() {
  if (!audio || !current) return;
  const t = current.track;
  const pos = audio.currentTime * 1000 - t.startMs;
  if (pos >= t.durationMs) { stop(); return; }
  set({ progress: Math.max(0, Math.min(1, pos / t.durationMs)) });
}

async function onError() {
  if (!audio || !current) return;
  const { key, track } = current;
  // Süresi dolmuş akış adresi olabilir: Audius adresi yeniden üretilir ve bir kez daha denenir
  if (!retried && track.provider === 'audius') {
    retried = true;
    audio.src = audiusStreamUrl(track.trackId);
    seekAndPlay(track);
    return;
  }
  if (current?.key === key) set({ playing: false, loading: false, failed: true });
}

function seekAndPlay(track: MusicTrack) {
  const a = el();
  const go = () => {
    try { a.currentTime = track.startMs / 1000; } catch { /* meta yok */ }
    a.play().catch(() => set({ playing: false, loading: false, failed: true }));
  };
  if (a.readyState >= 1) go();
  else a.addEventListener('loadedmetadata', go, { once: true });
  a.load();
  // iOS: kullanıcı hareketi içinde play() çağrısı kaybolmasın
  a.play().catch(() => { /* loadedmetadata sonrası tekrar denenecek */ });
}

export function toggle(key: string, track: MusicTrack) {
  const a = el();
  const s = get(playState);
  if (current?.key === key && s.key === key) {
    if (a.paused) a.play().catch(() => set({ failed: true }));
    else a.pause();
    return;
  }
  stop();
  current = { key, track };
  retried = false;
  playState.set({ key, playing: false, loading: true, progress: 0, failed: false });
  a.src = track.previewUrl;
  seekAndPlay(track);
}

export function stop() {
  if (audio) { audio.pause(); audio.removeAttribute('src'); audio.load(); }
  current = null;
  playState.set(IDLE);
}

// Kesit seçici için: tam parça dışı kaynaklarda uzunluk bilgisi
export const needsSeek = (t: MusicTrack) => isFull(t) || t.startMs > 0;
