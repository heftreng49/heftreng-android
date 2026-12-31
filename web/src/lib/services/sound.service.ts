// Android SoundRepository.kt karşılığı — kullanıcı ses kütüphanesi.
// Meta veri: Firestore `sounds/{id}` ve `musicSaves/{uid}_{provider}_{trackId}`.
// Dosyalar: Cloudflare R2, Worker üzerinden (PUT/DELETE: Firebase ID token ile).
import {
  collection, doc, getDoc, getDocs, setDoc, deleteDoc, updateDoc,
  query, where, orderBy, limit, increment, serverTimestamp,
} from 'firebase/firestore';
import { auth, db } from '$lib/firebase/config';
import { WORKER_URL, MAX_CLIP_MS, MIN_CLIP_MS, PREVIEW_MS, type MusicTrack } from '$lib/models/music';

export const MAX_BYTES        = 5 * 1024 * 1024;    // Worker sınırı
export const MAX_SOURCE_BYTES = 40 * 1024 * 1024;   // tarayıcıda çözülecek kaynak dosya
export const MAX_SOURCE_MS    = 12 * 60_000;        // 12 dk (bellek için)
export const CLIP_RATE        = 22_050;             // Hz, mono, 16-bit WAV → 90 sn ≈ 3,9 MB

export interface Sound {
  id: string; uid: string; authorName: string; title: string;
  url: string; durationMs: number; usageCount: number; key: string;
}

function toSound(id: string, d: Record<string, any>): Sound {
  return {
    id,
    uid:        d.uid ?? '',
    authorName: d.authorName ?? '',
    title:      d.title ?? '',
    url:        d.url ?? '',
    durationMs: Number(d.durationMs) || 0,
    usageCount: Number(d.usageCount) || 0,
    key:        d.key ?? '',
  };
}

export function soundToTrack(s: Sound): MusicTrack {
  return {
    provider: 'sound', trackId: s.id,
    title: s.title, artist: s.authorName || 'Kullanıcı sesi',
    coverUrl: '', previewUrl: s.url,
    startMs: 0, durationMs: Math.min(s.durationMs, PREVIEW_MS), totalMs: s.durationMs,
  };
}

const col = () => collection(db, 'sounds');

export async function popularSounds(): Promise<Sound[]> {
  const snap = await getDocs(query(col(), orderBy('usageCount', 'desc'), limit(30)));
  return snap.docs.map(d => toSound(d.id, d.data()));
}

// Başlık ön eki araması (titleLower)
export async function searchSounds(q: string): Promise<Sound[]> {
  const t = q.trim().toLowerCase();
  if (!t) return [];
  const snap = await getDocs(query(col(),
    where('titleLower', '>=', t), where('titleLower', '<=', t + '\uf8ff'), limit(20)));
  return snap.docs.map(d => toSound(d.id, d.data()));
}

export async function mySounds(uid: string): Promise<Sound[]> {
  const snap = await getDocs(query(col(), where('uid', '==', uid), limit(100)));
  return snap.docs
    .map(d => ({ s: toSound(d.id, d.data()), t: (d.data() as any).createdAt?.seconds ?? 0 }))
    .sort((a, b) => b.t - a.t)
    .map(x => x.s);
}

export async function getSound(id: string): Promise<Sound | null> {
  const snap = await getDoc(doc(db, 'sounds', id));
  return snap.exists() ? toSound(snap.id, snap.data()) : null;
}

export async function incrementUsage(id: string): Promise<void> {
  try { await updateDoc(doc(db, 'sounds', id), { usageCount: increment(1) }); } catch { /* sessiz */ }
}

// ── Kaydedilenler (tüm sağlayıcılar) ────────────────────────────────────────
const saveId = (uid: string, t: { provider: string; trackId: string }) => `${uid}_${t.provider}_${t.trackId}`;

export async function setSaved(uid: string, t: MusicTrack, saved: boolean): Promise<void> {
  const ref = doc(db, 'musicSaves', saveId(uid, t));
  if (!saved) { await deleteDoc(ref); return; }
  await setDoc(ref, {
    uid, provider: t.provider, trackId: t.trackId,
    title: t.title, artist: t.artist, coverUrl: t.coverUrl,
    previewUrl: t.previewUrl, totalMs: t.totalMs,
    createdAt: serverTimestamp(),
  });
}

export async function savedTracks(uid: string): Promise<MusicTrack[]> {
  const snap = await getDocs(query(collection(db, 'musicSaves'), where('uid', '==', uid), limit(200)));
  return snap.docs
    .map(d => ({ d: d.data() as Record<string, any> }))
    .sort((a, b) => (b.d.createdAt?.seconds ?? 0) - (a.d.createdAt?.seconds ?? 0))
    .map(({ d }) => ({
      provider: d.provider, trackId: d.trackId, title: d.title ?? '', artist: d.artist ?? '',
      coverUrl: d.coverUrl ?? '', previewUrl: d.previewUrl ?? '',
      startMs: 0, durationMs: Math.min(Number(d.totalMs) || PREVIEW_MS, PREVIEW_MS),
      totalMs: Number(d.totalMs) || 0,
    } as MusicTrack));
}

export async function isSaved(uid: string, t: MusicTrack): Promise<boolean> {
  const snap = await getDoc(doc(db, 'musicSaves', saveId(uid, t)));
  return snap.exists();
}

// ── Yükleme ────────────────────────────────────────────────────────────────
function putToWorker(key: string, blob: Blob, token: string, onProgress: (f: number) => void): Promise<string> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('PUT', `${WORKER_URL}/${key}`);
    xhr.setRequestHeader('Authorization', `Bearer ${token}`);
    xhr.setRequestHeader('Content-Type', 'audio/wav');
    xhr.upload.onprogress = e => { if (e.lengthComputable) onProgress(e.loaded / e.total); };
    xhr.onerror = () => reject(new Error('Ağ hatası (Worker CORS ayarı güncel mi?)'));
    xhr.onload = () => {
      if (xhr.status < 200 || xhr.status >= 300) {
        reject(new Error(`Worker HTTP ${xhr.status}: ${xhr.responseText.slice(0, 160)}`));
        return;
      }
      try { resolve(JSON.parse(xhr.responseText).url as string); }
      catch { reject(new Error('Worker yanıtı okunamadı')); }
    };
    xhr.send(blob);
  });
}

export async function uploadClip(
  blob: Blob, durationMs: number, title: string, authorName: string,
  onProgress: (f: number) => void,
): Promise<Sound> {
  const user = auth.currentUser;
  if (!user) throw new Error('Giriş yapılmamış');
  if (blob.size < 1 || blob.size > MAX_BYTES) throw new Error('Dosya boyutu geçersiz');
  if (durationMs < MIN_CLIP_MS || durationMs > MAX_CLIP_MS) throw new Error('Süre geçersiz');
  const cleanTitle = title.trim().slice(0, 100);
  if (!cleanTitle) throw new Error('Başlık gerekli');

  const ref   = doc(col());
  const key   = `sounds/${user.uid}/${ref.id}.wav`;
  const token = await user.getIdToken();
  const url   = await putToWorker(key, blob, token, onProgress);
  if (new URL(url).hostname !== new URL(WORKER_URL).hostname) throw new Error('Worker adresi beklenmedik: ' + url);

  await setDoc(ref, {
    uid: user.uid, authorName: authorName.trim().slice(0, 60),
    title: cleanTitle, titleLower: cleanTitle.toLowerCase(),
    url, key, durationMs, sizeBytes: blob.size, usageCount: 0,
    createdAt: serverTimestamp(),
  });
  return toSound(ref.id, { uid: user.uid, authorName, title: cleanTitle, url, key, durationMs, usageCount: 0 });
}

export async function deleteSound(s: Sound): Promise<void> {
  const user = auth.currentUser;
  if (!user || user.uid !== s.uid) throw new Error('Yetki yok');
  await deleteDoc(doc(db, 'sounds', s.id));
  if (s.key) {
    try {
      const token = await user.getIdToken();
      await fetch(`${WORKER_URL}/${s.key}`, { method: 'DELETE', headers: { Authorization: `Bearer ${token}` } });
    } catch { /* dosya kalsa da kayıt silindi */ }
  }
}

// ── Tarayıcıda kesme + küçültme (WAV, mono, 22,05 kHz) ──────────────────────
export interface DecodedSource { buffer: AudioBuffer; totalMs: number; peaks: number[]; }

export async function decodeSource(file: File): Promise<DecodedSource> {
  if (file.size > MAX_SOURCE_BYTES) throw new Error('Dosya çok büyük (en fazla 40 MB).');
  const Ctx = window.AudioContext ?? (window as any).webkitAudioContext;
  const ctx = new Ctx();
  try {
    const buffer = await ctx.decodeAudioData(await file.arrayBuffer());
    const totalMs = Math.round(buffer.duration * 1000);
    if (totalMs > MAX_SOURCE_MS) throw new Error('Kaynak en fazla 12 dakika olabilir.');
    if (totalMs < MIN_CLIP_MS)   throw new Error('Kaynak en az 5 saniye olmalı.');
    return { buffer, totalMs, peaks: computePeaks(buffer, 90) };
  } finally { ctx.close?.(); }
}

function computePeaks(buf: AudioBuffer, bars: number): number[] {
  const ch = buf.getChannelData(0);
  const step = Math.max(1, Math.floor(ch.length / bars));
  const out: number[] = [];
  for (let i = 0; i < bars; i++) {
    let sum = 0, n = 0;
    for (let j = i * step; j < Math.min(ch.length, (i + 1) * step); j += 16) { sum += ch[j] * ch[j]; n++; }
    out.push(Math.sqrt(sum / Math.max(1, n)));
  }
  const mx = Math.max(...out, 1e-6);
  return out.map(v => Math.max(0.08, v / mx));
}

export async function renderClipWav(buffer: AudioBuffer, startMs: number, durationMs: number): Promise<Blob> {
  const frames = Math.ceil((durationMs / 1000) * CLIP_RATE);
  const off = new OfflineAudioContext(1, frames, CLIP_RATE);   // mono → çok kanallı kaynak otomatik karıştırılır
  const src = off.createBufferSource();
  src.buffer = buffer;
  const gain = off.createGain();
  // 40 ms giriş / 120 ms çıkış yumuşatması (tık sesini önler)
  const dur = durationMs / 1000;
  gain.gain.setValueAtTime(0, 0);
  gain.gain.linearRampToValueAtTime(1, 0.04);
  gain.gain.setValueAtTime(1, Math.max(0.04, dur - 0.12));
  gain.gain.linearRampToValueAtTime(0, dur);
  src.connect(gain); gain.connect(off.destination);
  src.start(0, startMs / 1000, dur);
  const rendered = await off.startRendering();
  return encodeWav(rendered.getChannelData(0), CLIP_RATE);
}

function encodeWav(samples: Float32Array, rate: number): Blob {
  const buf = new ArrayBuffer(44 + samples.length * 2);
  const v = new DataView(buf);
  const w = (o: number, s: string) => { for (let i = 0; i < s.length; i++) v.setUint8(o + i, s.charCodeAt(i)); };
  w(0, 'RIFF'); v.setUint32(4, 36 + samples.length * 2, true); w(8, 'WAVE');
  w(12, 'fmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, 1, true);
  v.setUint32(24, rate, true); v.setUint32(28, rate * 2, true); v.setUint16(32, 2, true); v.setUint16(34, 16, true);
  w(36, 'data'); v.setUint32(40, samples.length * 2, true);
  for (let i = 0; i < samples.length; i++) {
    const s = Math.max(-1, Math.min(1, samples[i]));
    v.setInt16(44 + i * 2, s < 0 ? s * 0x8000 : s * 0x7fff, true);
  }
  return new Blob([buf], { type: 'audio/wav' });
}
