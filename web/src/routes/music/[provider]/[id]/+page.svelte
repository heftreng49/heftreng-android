<!-- Android MusicDetailScreen karşılığı: ses sayfası — çal, kaydet, "Bu sesi kullan", bu sesi kullanan gönderiler -->
<script lang="ts">
  import { onMount, onDestroy } from 'svelte';
  import { page } from '$app/stores';
  import { goto } from '$app/navigation';
  import { collection, query, where, limit, getDocs } from 'firebase/firestore';
  import { db } from '$lib/firebase/config';
  import PostCard from '$lib/components/PostCard.svelte';
  import { currentUser } from '$lib/stores/auth';
  import { playState, toggle, stop, musicDraft } from '$lib/stores/musicPlayer';
  import {
    trackFromPost, sanitizeTrack, trackKey, fmtTime, isFull, PREVIEW_MS, type MusicTrack,
  } from '$lib/models/music';
  import { getSound, soundToTrack, isSaved, setSaved, type Sound } from '$lib/services/sound.service';
  import { enrichPosts, deletePost as svcDelete } from '$lib/services/feed.service';
  import { toggleLike, toggleSave } from '$lib/services/social.service';
  import { tsToMs } from '$lib/models/util';
  import type { Post } from '$lib/models/post';

  const provider = $derived($page.params.provider ?? '');
  const trackId  = $derived($page.params.id ?? '');

  let loading  = $state(true);
  let missing  = $state(false);     // ses silinmiş / bulunamadı
  let removed  = $state(false);
  let track    = $state<MusicTrack | null>(null);
  let sound    = $state<Sound | null>(null);
  let posts    = $state<Post[]>([]);
  let saved    = $state(false);
  let busy     = $state(false);

  const key      = $derived(track ? 'detail:' + trackKey(track) : '');
  const playing  = $derived($playState.key === key && $playState.playing);
  const loadingP = $derived($playState.key === key && $playState.loading);
  const failed   = $derived($playState.key === key && $playState.failed);
  const progress = $derived($playState.key === key ? $playState.progress : 0);

  onMount(load);
  onDestroy(() => { if (key && $playState.key === key) stop(); });

  async function load() {
    loading = true; missing = false; removed = false;
    try {
      const snap = await getDocs(query(
        collection(db, 'feed'),
        where('musicProvider', '==', provider),
        where('musicTrackId', '==', trackId),
        limit(40),
      ));
      let list = snap.docs
        .map(d => ({ id: d.id, ...d.data() } as unknown as Post))
        .filter(p => (p as any).moderationStatus !== 'removed')
        .sort((a, b) => tsToMs(b.ts) - tsToMs(a.ts));

      if (provider === 'sound') {
        try { sound = await getSound(trackId); } catch { sound = null; }
        if (sound) track = soundToTrack(sound);
        else if (list[0]) track = trackFromPost(list[0] as any);
        removed = !sound;
      } else if (list[0]) {
        track = trackFromPost(list[0] as any);
      }
      if (track) track = sanitizeTrack(track) ?? track;
      if (!track) { missing = true; return; }

      posts = await enrichPosts(list, $currentUser?.uid ?? null);
      if ($currentUser) { try { saved = await isSaved($currentUser.uid, track); } catch { /* sessiz */ } }
    } catch (e) {
      console.error(e);
      missing = true;
    } finally { loading = false; }
  }

  function play() {
    if (!track || removed) return;
    // Ses sayfasında kullanıcı sesinin tamamı çalınır; diğerlerinde gönderideki kesit
    const t: MusicTrack = provider === 'sound'
      ? { ...track, startMs: 0, durationMs: Math.max(track.totalMs, 5000) }
      : track;
    toggle(key, t);
  }

  async function toggleSaved() {
    if (!$currentUser) { goto('/login'); return; }
    if (!track || busy) return;
    busy = true;
    const was = saved;
    saved = !was;
    try { await setSaved($currentUser.uid, track, !was); }
    catch { saved = was; }
    finally { busy = false; }
  }

  function useSound() {
    if (!track || removed) return;
    if (!$currentUser) { goto('/login'); return; }
    const t = sanitizeTrack({
      ...track, startMs: 0,
      durationMs: Math.min(isFull(track) ? PREVIEW_MS : PREVIEW_MS, track.totalMs || PREVIEW_MS),
    });
    if (!t) return;
    stop();
    musicDraft.set(t);
    goto('/compose');
  }

  // ── Gönderi eylemleri (feed sayfasıyla aynı mantık) ───────────────────────
  async function handleLike(p: Post) {
    if (!$currentUser) { goto('/login'); return; }
    const was = p.isLikedByMe ?? false;
    posts = posts.map(x => x.id === p.id ? { ...x, isLikedByMe: !was, likesCount: Math.max(0, (x.likesCount ?? 0) + (was ? -1 : 1)) } : x);
    try { await toggleLike(p.id, $currentUser.uid, $currentUser.displayName ?? '', $currentUser.photoURL ?? '', was); }
    catch { posts = posts.map(x => x.id === p.id ? { ...x, isLikedByMe: was, likesCount: Math.max(0, (x.likesCount ?? 0) + (was ? 1 : -1)) } : x); }
  }
  async function handleSave(p: Post) {
    if (!$currentUser) { goto('/login'); return; }
    const was = p.isSavedByMe ?? false;
    posts = posts.map(x => x.id === p.id ? { ...x, isSavedByMe: !was } : x);
    try { await toggleSave(p.id, $currentUser.uid, was); }
    catch { posts = posts.map(x => x.id === p.id ? { ...x, isSavedByMe: was } : x); }
  }
  async function handleDelete(p: Post) {
    if (!$currentUser || $currentUser.uid !== p.uid) return;
    if (!confirm('Gönderiyi silmek istediğinize emin misiniz?')) return;
    await svcDelete(p.id);
    posts = posts.filter(x => x.id !== p.id);
  }
</script>

<svelte:head><title>{track ? track.title + ' — ' : ''}Heftreng</title></svelte:head>

<main class="wrap">
  <div class="topbar">
    <button class="back" onclick={() => history.length > 1 ? history.back() : goto('/feed')} aria-label="Geri">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" width="22" height="22"><polyline points="15 18 9 12 15 6"/></svg>
    </button>
    <span class="bar-title">Ses</span>
  </div>

  {#if loading}
    <p class="hint">Yükleniyor…</p>
  {:else if missing || !track}
    <p class="hint">Bu ses bulunamadı.</p>
  {:else}
    <section class="head">
      {#if track.coverUrl}
        <img class="cover" src={track.coverUrl} alt="" />
      {:else}
        <span class="cover ph">♪</span>
      {/if}
      <div class="info">
        <h1>{track.title}</h1>
        <p class="artist">{track.artist}</p>
        <p class="meta">
          {#if sound}{sound.usageCount} gönderi · {fmtTime(sound.durationMs)}
          {:else}{posts.length} gönderi{/if}
        </p>
      </div>
    </section>

    {#if removed}
      <p class="removed">Bu ses yükleyen tarafından kaldırıldı. Eski gönderilerde artık çalmaz.</p>
    {/if}

    <div class="player">
      <button class="bigplay" class:on={playing} onclick={play} disabled={removed} aria-label={playing ? 'Duraklat' : 'Oynat'}>
        {#if loadingP}<span class="spin"></span>
        {:else if playing}<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor"><rect x="6" y="5" width="4" height="14" rx="1"/><rect x="14" y="5" width="4" height="14" rx="1"/></svg>
        {:else}<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>{/if}
      </button>
      <div class="bar"><div class="fill" style="width:{progress * 100}%"></div></div>
      {#if failed}<span class="fail">oynatılamıyor</span>{/if}
    </div>

    <div class="actions">
      <button class="act" class:on={saved} onclick={toggleSaved} disabled={busy}>
        <svg viewBox="0 0 24 24" width="18" height="18" fill={saved ? 'currentColor' : 'none'} stroke="currentColor" stroke-width="2"><path d="M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z"/></svg>
        {saved ? 'Kaydedildi' : 'Kaydet'}
      </button>
      <button class="act primary" onclick={useSound} disabled={removed}>🎵 Bu sesi kullan</button>
    </div>

    <h2 class="sec">Bu sesi kullanan gönderiler</h2>
    {#if posts.length === 0}
      <p class="hint">Henüz gönderi yok.</p>
    {:else}
      {#each posts as post (post.id)}
        <PostCard
          {post}
          currentUid={$currentUser?.uid ?? null}
          onLike={handleLike}
          onSave={handleSave}
          onComment={(p) => goto('/post/' + p.id)}
          onDelete={handleDelete}
          onEdit={(p) => goto('/compose?edit=' + p.id)}
        />
      {/each}
    {/if}
  {/if}
</main>

<style>
  .wrap { max-width: 640px; margin: 0 auto; padding: 0 12px 80px; }
  .topbar { display: flex; align-items: center; gap: 8px; height: 52px; }
  .back { background: none; border: none; color: var(--on-bg); cursor: pointer; padding: 6px; display: flex; }
  .bar-title { font-weight: 700; font-size: 16px; color: var(--on-bg); }
  .hint { text-align: center; color: var(--muted); font-size: 14px; padding: 28px 8px; margin: 0; }
  .head { display: flex; gap: 14px; align-items: center; margin: 8px 0 14px; }
  .cover { flex: none; width: 96px; height: 96px; border-radius: 14px; object-fit: cover; background: var(--surface-var); }
  .cover.ph { display: inline-flex; align-items: center; justify-content: center; font-size: 36px; color: var(--primary); }
  .info { min-width: 0; }
  h1 { font-size: 18px; margin: 0 0 4px; color: var(--on-bg); word-break: break-word; }
  .artist { margin: 0; font-size: 14px; color: var(--on-surface); }
  .meta { margin: 4px 0 0; font-size: 12px; color: var(--muted); }
  .removed { background: color-mix(in srgb, var(--error) 12%, transparent); color: var(--error); border-radius: 10px; padding: 10px 12px; font-size: 13px; margin: 0 0 12px; }
  .player { display: flex; align-items: center; gap: 12px; margin-bottom: 14px; }
  .bigplay { flex: none; width: 48px; height: 48px; border-radius: 50%; border: none; cursor: pointer; background: color-mix(in srgb, var(--primary) 16%, transparent); color: var(--primary); display: inline-flex; align-items: center; justify-content: center; }
  .bigplay.on { background: var(--primary); color: #fff; }
  .bigplay:disabled { opacity: .5; cursor: default; }
  .bar { flex: 1; height: 4px; border-radius: 4px; background: var(--divider); overflow: hidden; }
  .fill { height: 100%; background: var(--primary); transition: width .2s linear; }
  .fail { font-size: 12px; color: var(--error); }
  .actions { display: flex; gap: 10px; margin-bottom: 18px; }
  .act { flex: 1; display: inline-flex; align-items: center; justify-content: center; gap: 6px; padding: 11px 12px; border-radius: 12px; border: 1px solid var(--divider); background: var(--surface); color: var(--on-bg); font: inherit; font-size: 14px; font-weight: 600; cursor: pointer; }
  .act.on { color: var(--primary); border-color: var(--primary); }
  .act.primary { background: var(--primary); border-color: var(--primary); color: #fff; }
  .act:disabled { opacity: .5; cursor: default; }
  .sec { font-size: 14px; font-weight: 700; color: var(--on-bg); margin: 0 0 10px; }
  .spin { width: 18px; height: 18px; border-radius: 50%; border: 2px solid currentColor; border-right-color: transparent; animation: sp .7s linear infinite; }
  @keyframes sp { to { transform: rotate(360deg); } }
</style>
