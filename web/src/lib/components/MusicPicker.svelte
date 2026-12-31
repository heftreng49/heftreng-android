<!-- Android MusicPickerSheet + SoundLibraryPanel + NewSoundDialog karşılığı (tek modal, 3 görünüm):
     browse → liste/arama, trim → kesit seçimi, new → yeni ses yükleme -->
<script lang="ts">
  import { untrack } from 'svelte';
  import Modal from './Modal.svelte';
  import ClipWindow from './ClipWindow.svelte';
  import { currentUser, userProfile } from '$lib/stores/auth';
  import { playState, toggle, stop } from '$lib/stores/musicPlayer';
  import {
    isFull, trackKey, sanitizeTrack, fmtTime,
    MAX_CLIP_MS, MIN_CLIP_MS, PREVIEW_MS, type MusicTrack,
  } from '$lib/models/music';
  import { searchTracks } from '$lib/services/music.service';
  import {
    popularSounds, searchSounds, mySounds, savedTracks, setSaved, deleteSound, soundToTrack,
    decodeSource, renderClipWav, uploadClip, MAX_BYTES, type Sound, type DecodedSource,
  } from '$lib/services/sound.service';

  interface Props { open: boolean; onpick: (t: MusicTrack) => void; }
  let { open = $bindable(false), onpick }: Props = $props();

  type View = 'browse' | 'trim' | 'new';
  let view      = $state<View>('browse');
  let source    = $state<'songs' | 'sounds'>('songs');
  let tab       = $state<'popular' | 'saved' | 'mine'>('popular');
  let q         = $state('');
  let results   = $state<MusicTrack[]>([]);
  let loading   = $state(false);
  let errorMsg  = $state('');
  let savedKeys = $state<Set<string>>(new Set());
  let mineMap   = $state<Map<string, Sound>>(new Map());
  let reqId = 0;
  let timer: ReturnType<typeof setTimeout>;

  const uid = $derived($currentUser?.uid ?? '');

  // ── Liste yükleme ────────────────────────────────────────────────────────
  async function refresh() {
    const my = ++reqId;
    loading = true; errorMsg = '';
    try {
      const term = q.trim();
      let list: MusicTrack[] = [];
      if (source === 'songs') {
        list = term.length >= 2 ? await searchTracks(term) : [];
      } else if (term) {
        list = (await searchSounds(term)).map(soundToTrack);
      } else if (tab === 'popular') {
        list = (await popularSounds()).map(soundToTrack);
      } else if (tab === 'saved') {
        list = uid ? await savedTracks(uid) : [];
      } else {
        const l = uid ? await mySounds(uid) : [];
        mineMap = new Map(l.map(s => [s.id, s]));
        list = l.map(soundToTrack);
      }
      if (my === reqId) results = list;
    } catch (e) {
      console.error(e);
      if (my === reqId) { results = []; errorMsg = 'Liste yüklenemedi.'; }
    } finally { if (my === reqId) loading = false; }
  }

  function onSearchInput() {
    clearTimeout(timer);
    timer = setTimeout(refresh, 350);
  }
  function setSource(s: 'songs' | 'sounds') { source = s; q = ''; results = []; stop(); refresh(); }
  function setTab(t: 'popular' | 'saved' | 'mine') { tab = t; q = ''; stop(); refresh(); }

  async function loadSavedKeys() {
    if (!uid) return;
    try { savedKeys = new Set((await savedTracks(uid)).map(trackKey)); } catch { /* sessiz */ }
  }

  $effect(() => {
    if (open) untrack(() => { view = 'browse'; q = ''; results = []; loadSavedKeys(); refresh(); });
    else untrack(() => { stop(); clearTimeout(timer); resetNew(); });
  });

  // ── Kaydet / sil ─────────────────────────────────────────────────────────
  async function toggleSave(t: MusicTrack) {
    if (!uid) return;
    const k = trackKey(t);
    const was = savedKeys.has(k);
    const next = new Set(savedKeys);
    if (was) next.delete(k); else next.add(k);
    savedKeys = next;
    try {
      await setSaved(uid, t, !was);
      if (tab === 'saved' && source === 'sounds' && was) results = results.filter(r => trackKey(r) !== k);
    } catch {
      const rb = new Set(savedKeys);
      if (was) rb.add(k); else rb.delete(k);
      savedKeys = rb;
    }
  }

  async function removeSound(t: MusicTrack) {
    const s = mineMap.get(t.trackId);
    if (!s || !confirm(`“${s.title}” sesi silinsin mi? Bu sesi kullanan gönderilerde çalmaz.`)) return;
    try { await deleteSound(s); results = results.filter(r => r.trackId !== t.trackId); stop(); }
    catch { errorMsg = 'Silinemedi.'; }
  }

  // ── Kesit seçimi ─────────────────────────────────────────────────────────
  let sel     = $state<MusicTrack | null>(null);
  let lenMs   = $state(PREVIEW_MS);
  let startMs = $state(0);

  const selTotal = $derived(sel ? (sel.totalMs || (isFull(sel) ? lenMs : PREVIEW_MS)) : 0);
  const selLens  = $derived.by(() => {
    if (!sel) return [] as number[];
    const base = isFull(sel) ? [15, 30, 60, 90] : [5, 10, 15, 20, 30];
    const ok = base.filter(s => s * 1000 <= selTotal + 500);
    return ok.length ? ok : [Math.max(1, Math.floor(selTotal / 1000))];
  });

  function chooseTrack(t: MusicTrack) {
    stop();
    sel = t;
    const total = t.totalMs || PREVIEW_MS;
    lenMs   = Math.min(isFull(t) ? PREVIEW_MS : PREVIEW_MS, total);
    startMs = 0;
    view = 'trim';
  }
  function setLen(sec: number) { stop(); lenMs = sec * 1000; startMs = Math.min(startMs, Math.max(0, selTotal - lenMs)); }
  function previewSel() { if (sel) toggle('pick:trim', { ...sel, startMs, durationMs: lenMs }); }
  function confirmSel() {
    if (!sel) return;
    const t = sanitizeTrack({ ...sel, startMs, durationMs: lenMs });
    if (!t) { errorMsg = 'Bu ses eklenemedi.'; return; }
    stop(); onpick(t); open = false;
  }
  function backToBrowse() { stop(); view = 'browse'; }

  // ── Yeni ses yükleme ─────────────────────────────────────────────────────
  let nFile     = $state<File | null>(null);
  let nSrc      = $state<DecodedSource | null>(null);
  let nStart    = $state(0);
  let nLen      = $state(30_000);
  let nTitle    = $state('');
  let nPhase    = $state<'idle' | 'decoding' | 'rendering' | 'uploading'>('idle');
  let nProgress = $state(0);
  let nError    = $state('');
  let nUrl      = '';

  const nLens = $derived.by(() => {
    if (!nSrc) return [] as number[];
    const ok = [15, 30, 60, 90].filter(s => s * 1000 <= nSrc!.totalMs + 500);
    return ok.length ? ok : [Math.max(5, Math.floor(nSrc.totalMs / 1000))];
  });

  function resetNew() {
    if (nUrl) { URL.revokeObjectURL(nUrl); nUrl = ''; }
    nFile = null; nSrc = null; nStart = 0; nLen = 30_000; nTitle = '';
    nPhase = 'idle'; nProgress = 0; nError = '';
  }
  function openNew() { stop(); resetNew(); view = 'new'; }

  async function onFile(e: Event) {
    const f = (e.target as HTMLInputElement).files?.[0];
    (e.target as HTMLInputElement).value = '';
    if (!f) return;
    resetNew(); nFile = f; nPhase = 'decoding';
    try {
      nSrc = await decodeSource(f);
      nUrl = URL.createObjectURL(f);
      nLen = Math.min(30_000, nSrc.totalMs);
      nTitle = f.name.replace(/\.[^.]+$/, '').slice(0, 100);
    } catch (err: any) {
      nError = err?.message ?? 'Dosya okunamadı.'; nFile = null;
    } finally { nPhase = 'idle'; }
  }
  function nSetLen(sec: number) { stop(); nLen = sec * 1000; if (nSrc) nStart = Math.min(nStart, Math.max(0, nSrc.totalMs - nLen)); }
  function nPreview() {
    if (!nSrc || !nUrl) return;
    toggle('pick:new', { provider: 'sound', trackId: 'local', title: nTitle, artist: '', coverUrl: '',
      previewUrl: nUrl, startMs: nStart, durationMs: nLen, totalMs: nSrc.totalMs });
  }
  async function upload() {
    if (!nSrc || !nTitle.trim() || nPhase !== 'idle') return;
    stop(); nError = '';
    try {
      nPhase = 'rendering';
      const blob = await renderClipWav(nSrc.buffer, nStart, nLen);
      if (blob.size > MAX_BYTES) throw new Error('Kesit çok büyük, daha kısa seç.');
      nPhase = 'uploading'; nProgress = 0;
      await uploadClip(blob, nLen, nTitle,
        $userProfile?.displayName || $currentUser?.displayName || '', f => (nProgress = f));
      resetNew();
      source = 'sounds'; tab = 'mine'; q = ''; view = 'browse';
      refresh();
    } catch (err: any) {
      nError = (nPhase === 'rendering' ? 'Kesme/sıkıştırma başarısız: ' : 'Yükleme başarısız: ') + (err?.message ?? err);
      nPhase = 'idle';
    }
  }

  const isPlayingKey = (k: string) => $playState.key === k && $playState.playing;
  const isLoadingKey = (k: string) => $playState.key === k && $playState.loading;
  const label = (t: MusicTrack) =>
    t.provider === 'sound' ? 'Kullanıcı sesi' : t.provider === 'audius' ? 'Tam şarkı' : '30 sn önizleme';
</script>

<Modal bind:open title={view === 'new' ? 'Yeni ses' : view === 'trim' ? 'Kesiti seç' : 'Müzik ekle'} maxWidth="520px" onclose={() => stop()}>
  {#if view === 'browse'}
    <div class="seg">
      <button class:on={source === 'songs'}  onclick={() => setSource('songs')}>Şarkılar</button>
      <button class:on={source === 'sounds'} onclick={() => setSource('sounds')}>Kullanıcı sesleri</button>
    </div>

    {#if source === 'sounds' && !q.trim()}
      <div class="tabs">
        <button class:on={tab === 'popular'} onclick={() => setTab('popular')}>Popüler</button>
        <button class:on={tab === 'saved'}   onclick={() => setTab('saved')}>Kaydedilenler</button>
        <button class:on={tab === 'mine'}    onclick={() => setTab('mine')}>Seslerim</button>
      </div>
    {/if}

    <div class="searchrow">
      <input class="search" type="search" bind:value={q} oninput={onSearchInput}
        placeholder={source === 'songs' ? 'Şarkı veya sanatçı ara' : 'Ses ara'} />
      {#if source === 'sounds'}
        <button class="newbtn" onclick={openNew}>＋ Yeni ses</button>
      {/if}
    </div>

    <div class="list">
      {#if loading}
        <p class="hint">Yükleniyor…</p>
      {:else if errorMsg}
        <p class="hint err">{errorMsg}</p>
      {:else if results.length === 0}
        <p class="hint">
          {#if source === 'songs'}{q.trim().length < 2 ? 'Şarkı veya sanatçı adı yaz.' : 'Sonuç bulunamadı.'}
          {:else if tab === 'mine' && !q.trim()}Henüz ses yüklemedin. “Yeni ses” ile başla.
          {:else if tab === 'saved' && !q.trim()}Kaydettiğin ses yok.
          {:else}Ses bulunamadı.{/if}
        </p>
      {:else}
        {#each results as t (trackKey(t))}
          {@const k = 'pick:' + trackKey(t)}
          <div class="row">
            <button class="play" aria-label="Önizle" onclick={() => toggle(k, t)}>
              {#if isLoadingKey(k)}<span class="spin"></span>
              {:else if isPlayingKey(k)}<svg viewBox="0 0 24 24" width="14" height="14" fill="currentColor"><rect x="6" y="5" width="4" height="14" rx="1"/><rect x="14" y="5" width="4" height="14" rx="1"/></svg>
              {:else}<svg viewBox="0 0 24 24" width="14" height="14" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>{/if}
            </button>
            <button class="info" onclick={() => chooseTrack(t)}>
              {#if t.coverUrl}<img class="cover" src={t.coverUrl} alt="" loading="lazy" />{:else}<span class="cover ph">♪</span>{/if}
              <span class="txt">
                <span class="ttl">{t.title}</span>
                <span class="sub">{t.artist}{#if t.artist} · {/if}{label(t)}{#if t.provider === 'sound'} · {fmtTime(t.totalMs)}{/if}</span>
              </span>
            </button>
            <button class="ico" class:on={savedKeys.has(trackKey(t))} aria-label="Kaydet" onclick={() => toggleSave(t)}>
              <svg viewBox="0 0 24 24" width="18" height="18" fill={savedKeys.has(trackKey(t)) ? 'currentColor' : 'none'} stroke="currentColor" stroke-width="2"><path d="M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z"/></svg>
            </button>
            {#if source === 'sounds' && tab === 'mine' && mineMap.has(t.trackId)}
              <button class="ico del" aria-label="Sil" onclick={() => removeSound(t)}>🗑</button>
            {/if}
          </div>
        {/each}
      {/if}
    </div>

  {:else if view === 'trim' && sel}
    <div class="trimhead">
      {#if sel.coverUrl}<img class="cover big" src={sel.coverUrl} alt="" />{:else}<span class="cover big ph">♪</span>{/if}
      <div class="txt"><span class="ttl">{sel.title}</span><span class="sub">{sel.artist}</span></div>
    </div>
    <p class="lbl">Uzunluk</p>
    <div class="chips">
      {#each selLens as s}
        <button class:on={Math.round(lenMs / 1000) === s} onclick={() => setLen(s)}>{s} sn</button>
      {/each}
    </div>
    <p class="lbl">Başlangıç — kaydır</p>
    <ClipWindow totalMs={selTotal} {lenMs} bind:startMs onchange={() => stop()} />
    {#if errorMsg}<p class="hint err">{errorMsg}</p>{/if}
    <div class="actions">
      <button class="ghost" onclick={backToBrowse}>Geri</button>
      <button class="ghost" onclick={previewSel}>{isPlayingKey('pick:trim') ? 'Durdur' : '▶ Seçimi dinle'}</button>
      <button class="primary" onclick={confirmSel}>Ekle</button>
    </div>

  {:else if view === 'new'}
    {#if !nSrc}
      <p class="lbl">Bir ses dosyası seç (mp3, m4a, wav… en fazla 40 MB / 12 dk). Kesit {MIN_CLIP_MS / 1000}–{MAX_CLIP_MS / 1000} sn olabilir.</p>
      <label class="filebtn">
        {nPhase === 'decoding' ? 'Dosya okunuyor…' : 'Dosya seç'}
        <input type="file" accept="audio/*" onchange={onFile} hidden disabled={nPhase === 'decoding'} />
      </label>
      {#if nError}<p class="hint err">{nError}</p>{/if}
      <div class="actions"><button class="ghost" onclick={() => { resetNew(); view = 'browse'; }}>Geri</button></div>
    {:else}
      <input class="titlein" bind:value={nTitle} maxlength="100" placeholder="Ses başlığı" disabled={nPhase !== 'idle'} />
      <p class="lbl">Uzunluk</p>
      <div class="chips">
        {#each nLens as s}
          <button class:on={Math.round(nLen / 1000) === s} disabled={nPhase !== 'idle'} onclick={() => nSetLen(s)}>{s} sn</button>
        {/each}
      </div>
      <p class="lbl">Başlangıç — kaydır</p>
      <ClipWindow totalMs={nSrc.totalMs} lenMs={nLen} peaks={nSrc.peaks} bind:startMs={nStart} onchange={() => stop()} />
      {#if nPhase === 'uploading'}
        <div class="prog"><div style="width:{nProgress * 100}%"></div></div>
        <p class="hint">Yükleniyor… %{Math.round(nProgress * 100)}</p>
      {:else if nPhase === 'rendering'}
        <p class="hint">Kesiliyor ve sıkıştırılıyor…</p>
      {/if}
      {#if nError}<p class="hint err">{nError}</p>{/if}
      <div class="actions">
        <button class="ghost" disabled={nPhase !== 'idle'} onclick={() => { stop(); resetNew(); view = 'browse'; }}>Vazgeç</button>
        <button class="ghost" disabled={nPhase !== 'idle'} onclick={nPreview}>{isPlayingKey('pick:new') ? 'Durdur' : '▶ Seçimi dinle'}</button>
        <button class="primary" disabled={nPhase !== 'idle' || !nTitle.trim()} onclick={upload}>Yükle</button>
      </div>
    {/if}
  {/if}
</Modal>

<style>
  .seg, .tabs { display: flex; gap: 6px; margin-bottom: 10px; }
  .seg button, .tabs button, .chips button {
    flex: 1; padding: 8px 10px; border-radius: 999px; border: 1px solid var(--divider);
    background: var(--surface); color: var(--on-bg); font: inherit; font-size: 13px; font-weight: 600; cursor: pointer;
  }
  .seg button.on, .tabs button.on, .chips button.on { background: var(--primary); border-color: var(--primary); color: #fff; }
  .tabs button { font-size: 12px; padding: 6px 8px; }
  .searchrow { display: flex; gap: 8px; margin-bottom: 10px; }
  .search, .titlein {
    flex: 1; min-width: 0; padding: 10px 12px; border-radius: 10px; border: 1px solid var(--divider);
    background: var(--surface-var); color: var(--on-bg); font: inherit; font-size: 14px;
  }
  .titlein { width: 100%; box-sizing: border-box; margin-bottom: 4px; }
  .newbtn { flex: none; padding: 0 12px; border-radius: 10px; border: none; background: var(--primary); color: #fff; font: inherit; font-size: 13px; font-weight: 600; cursor: pointer; }
  .list { max-height: 50vh; overflow-y: auto; margin: 0 -4px; }
  .row { display: flex; align-items: center; gap: 6px; padding: 6px 4px; }
  .play { flex: none; width: 34px; height: 34px; border-radius: 50%; border: none; cursor: pointer; background: color-mix(in srgb, var(--primary) 14%, transparent); color: var(--primary); display: inline-flex; align-items: center; justify-content: center; }
  .info { flex: 1; min-width: 0; display: flex; align-items: center; gap: 10px; background: none; border: none; padding: 0; cursor: pointer; text-align: left; font: inherit; color: inherit; }
  .cover { flex: none; width: 42px; height: 42px; border-radius: 8px; object-fit: cover; background: var(--surface-var); }
  .cover.ph { display: inline-flex; align-items: center; justify-content: center; color: var(--primary); font-size: 18px; }
  .cover.big { width: 56px; height: 56px; }
  .txt { display: flex; flex-direction: column; min-width: 0; }
  .ttl { font-size: 14px; font-weight: 600; color: var(--on-bg); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .sub { font-size: 12px; color: var(--muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .ico { flex: none; background: none; border: none; cursor: pointer; color: var(--muted); padding: 6px; }
  .ico.on { color: var(--primary); }
  .ico.del { font-size: 15px; }
  .hint { font-size: 13px; color: var(--muted); text-align: center; padding: 18px 8px; margin: 0; }
  .hint.err { color: var(--error); }
  .trimhead { display: flex; align-items: center; gap: 12px; margin-bottom: 8px; }
  .lbl { font-size: 12px; font-weight: 700; color: var(--muted); margin: 12px 0 6px; }
  .chips { display: flex; gap: 6px; flex-wrap: wrap; }
  .chips button { flex: none; padding: 6px 12px; }
  .actions { display: flex; gap: 8px; margin-top: 16px; justify-content: flex-end; }
  .ghost, .primary { padding: 9px 14px; border-radius: 10px; font: inherit; font-size: 13px; font-weight: 600; cursor: pointer; }
  .ghost { background: var(--surface); border: 1px solid var(--divider); color: var(--on-bg); }
  .primary { background: var(--primary); border: none; color: #fff; }
  button:disabled { opacity: .5; cursor: default; }
  .filebtn { display: block; text-align: center; padding: 22px; border: 2px dashed var(--divider); border-radius: 12px; color: var(--primary); font-weight: 700; cursor: pointer; }
  .prog { height: 6px; border-radius: 6px; background: var(--divider); margin-top: 12px; overflow: hidden; }
  .prog div { height: 100%; background: var(--primary); transition: width .15s; }
  .spin { width: 13px; height: 13px; border-radius: 50%; border: 2px solid currentColor; border-right-color: transparent; animation: sp .7s linear infinite; }
  @keyframes sp { to { transform: rotate(360deg); } }
</style>
