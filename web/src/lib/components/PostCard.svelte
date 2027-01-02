<script lang="ts">
  // Android ConnectedPostCard / UnifiedCards karşılığı
  // Props: post + currentUid, event dispatcher'lar
  import Avatar     from './Avatar.svelte';
  import LikeButton from './LikeButton.svelte';
  import QuoteCard   from './QuoteCard.svelte';
  import PostMusicLine from './PostMusicLine.svelte';
  import { goto } from '$app/navigation';
  import { trackFromPost } from '$lib/models/music';
  import { profileHref } from '$lib/utils/reserved';
  import { ago, shortNum } from '$lib/models/util';
  import type { Post } from '$lib/models/post';

  interface Props {
    post:       Post;
    currentUid: string | null;
    onLike?:    (post: Post) => void;
    onSave?:    (post: Post) => void;
    onComment?: (post: Post) => void;
    onDelete?:  (post: Post) => void;
    onEdit?:    (post: Post) => void;
  }
  let { post, currentUid, onLike, onSave, onComment, onDelete, onEdit }: Props = $props();

  let menuOpen   = $state(false);
  let expanded   = $state(false);
  const isLong   = $derived((post.text?.length ?? 0) > 280);
  const isOwner  = $derived(currentUid === post.uid);
  const music    = $derived(trackFromPost(post as any));

  function repostLabel(type: string): string {
    const map: Record<string, string> = {
      serial: '📖 Seri', chapter: '📄 Bölüm',
      book_chapter: '📄 Kitap Bölümü', blog: '📝 Blog',
      kf_lesson: '☀️ Kurdî Ders', grammar: '📚 Dilbilgisi',
      kf_achievement: '🏆 Başarı',
    };
    return map[type] ?? type;
  }
</script>

<!-- svelte-ignore a11y_click_events_have_key_events -->
<article
  class="card"
  onclick={() => window.location.href = '/post/' + post.id}
  role="button"
  tabindex="0"
>
  <!-- BAŞLIK -->
  <div class="card-head">
    <Avatar
      src={post.photoURL}
      name={post.displayName}
      size={44}
      href={profileHref(post.username, post.uid)}
    />
    <div class="meta">
      <a href={profileHref(post.username, post.uid)} class="display-name"
         onclick={(e) => e.stopPropagation()}>
        {post.displayName || 'Anonim'}
      </a>
      <div class="meta-row">
        {#if post.username}<span class="username">@{post.username}</span><span class="dot">·</span>{/if}
        <span class="time">{ago(post.ts)}</span>
      </div>
      {#if music}
        <PostMusicLine
          track={music}
          instanceKey={'post:' + post.id}
          onOpen={() => goto('/music/' + music?.provider + '/' + music?.trackId)}
        />
      {/if}
    </div>

    <!-- ⋮ Menü -->
    <!-- svelte-ignore a11y_click_events_have_key_events -->
    <div class="menu-wrap" onclick={(e) => e.stopPropagation()}>
      <button
        class="menu-btn"
        onclick={(e) => { e.stopPropagation(); menuOpen = !menuOpen; }}
        aria-label="Seçenekler"
      >
        <svg viewBox="0 0 24 24" fill="currentColor" width="18" height="18">
          <circle cx="12" cy="5" r="1.8"/>
          <circle cx="12" cy="12" r="1.8"/>
          <circle cx="12" cy="19" r="1.8"/>
        </svg>
      </button>
      {#if menuOpen}
        <div class="dropdown">
          {#if isOwner}
            <button class="dropdown-item" onclick={() => { menuOpen=false; onEdit?.(post); }}>
              ✏️ Düzenle
            </button>
            <button class="dropdown-item danger" onclick={() => { menuOpen=false; onDelete?.(post); }}>
              🗑️ Sil
            </button>
          {:else}
            <button class="dropdown-item danger" onclick={() => menuOpen=false}>
              🚩 Şikayet Et
            </button>
          {/if}
          <hr class="dropdown-sep" />
          <button class="dropdown-item" onclick={() => {
            menuOpen=false;
            const url = window.location.origin + '/post/' + post.id;
            if (navigator.share) navigator.share({ title: post.displayName, url });
            else { navigator.clipboard.writeText(url); }
          }}>
            🔗 Bağlantıyı Kopyala
          </button>
        </div>
      {/if}
    </div>
  </div>

  <!-- İÇERİK -->
  <div class="card-body">

    <!-- Alıntı kutusu — merkezi QuoteCard bileşeni (Android QuoteCompose.kt) -->
    {#if post.quoteText}
      <!-- svelte-ignore a11y_click_events_have_key_events -->
      <!-- svelte-ignore a11y_no_static_element_interactions -->
      <div onclick={(e) => e.stopPropagation()} style="margin-bottom:8px">
        <QuoteCard
          quoteText={post.quoteText}
          bookName={post.bookName ?? ''}
          authorName={post.authorName ?? ''}
          coverImg={post.coverImg ?? ''}
          bookId={(post as any).libraryBookId ?? (post as any).bookId ?? ''}
          authorId={(post as any).authorId ?? ''}
        />
      </div>
    {/if}

    {#if post.category}
      <span class="category-chip">{post.category}</span>
    {/if}
    {#if post.title}
      <h2 class="post-title">{post.title}</h2>
    {/if}
    {#if post.text}
      <p class="post-text" class:clamped={isLong && !expanded}>{post.text}</p>
      {#if isLong}
        <button class="read-more" onclick={(e) => { e.stopPropagation(); expanded = !expanded; }}>
          {expanded ? 'Daha az' : 'Devamını oku'}
        </button>
      {/if}
    {/if}

    {#if post.imageURL || post.imgUrl}
      <img src={post.imageURL || post.imgUrl} alt="gönderi görseli" class="post-img" />
    {/if}

    <!-- Repost embed -->
    {#if post.repostType && post.repostType !== 'kf_achievement'}
      <!-- svelte-ignore a11y_click_events_have_key_events -->
      <div
        class="repost-embed"
        onclick={(e) => { e.stopPropagation(); window.location.href = '/post/' + post.repostId; }}
        role="button"
        tabindex="0"
      >
        <div class="repost-label">{repostLabel(post.repostType)}</div>
        {#if post.repostAuthor}
          <div class="repost-author-row">
            <Avatar src={post.repostAuthorPhoto} name={post.repostAuthor} size={22} />
            <span class="repost-author-name">{post.repostAuthor}</span>
          </div>
        {/if}
        {#if post.repostText}
          <p class="repost-text">{post.repostText.slice(0, 200)}{post.repostText.length > 200 ? '…' : ''}</p>
        {/if}
        {#if post.repostTitle}
          <p class="repost-title">{post.repostTitle}</p>
        {/if}
      </div>
    {/if}
  </div>

  <!-- AKSİYON ÇUBUĞU (Android: beğen · yorum · boşluk · paylaş · kaydet) -->
  <!-- svelte-ignore a11y_click_events_have_key_events -->
  <div class="card-actions" onclick={(e) => e.stopPropagation()}>
    <LikeButton
      liked={post.isLikedByMe ?? false}
      count={post.likesCount ?? 0}
      onclick={() => onLike?.(post)}
    />

    <button class="action-btn" onclick={() => onComment?.(post)} aria-label="Yorum yap">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" width="21" height="21">
        <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>
      </svg>
      {#if (post.commentsCount ?? 0) > 0}<span>{shortNum(post.commentsCount ?? 0)}</span>{/if}
    </button>

    <span class="spacer"></span>

    <button class="action-btn icon-only" onclick={() => {
      const url = window.location.origin + '/post/' + post.id;
      if (navigator.share) navigator.share({ title: post.displayName, url });
      else navigator.clipboard.writeText(url);
    }} aria-label="Paylaş">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" width="19" height="19">
        <path d="M4 12v7a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-7"/><polyline points="16 6 12 2 8 6"/><line x1="12" y1="2" x2="12" y2="15"/>
      </svg>
    </button>

    <button
      class="action-btn icon-only"
      class:saved={post.isSavedByMe}
      onclick={() => onSave?.(post)}
      aria-label={post.isSavedByMe ? 'Kayıttan çıkar' : 'Kaydet'}
    >
      <svg viewBox="0 0 24 24" fill={post.isSavedByMe ? 'currentColor' : 'none'} stroke="currentColor" stroke-width="1.9" width="20" height="20">
        <path d="M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z"/>
      </svg>
    </button>
  </div>
</article>

<style>
  /* Android ile aynı: kart/gölge/yuvarlak köşe yok, yalnızca ince alt çizgi (Threads / X gibi) */
  .card {
    background: transparent;
    padding: 14px 16px;
    margin-bottom: 0;
    cursor: pointer;
    border-bottom: 0.5px solid var(--divider);
    transition: background .12s;
  }
  .card:hover { background: color-mix(in srgb, var(--on-bg) 2.5%, transparent); }

  .card-head { display: flex; align-items: flex-start; gap: 10px; margin-bottom: 12px; }
  .meta { flex: 1; min-width: 0; }
  .display-name {
    font-weight: 700; font-size: 14px; color: var(--on-bg);
    text-decoration: none; display: block;
    white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
  }
  .display-name:hover { text-decoration: underline; }
  .meta-row { display: flex; align-items: center; gap: 4px; font-size: 12px; color: var(--muted); margin-top: 1px; }
  .username { color: var(--muted); }
  .dot { color: var(--muted); opacity: .5; }

  .menu-wrap { position: relative; }
  .menu-btn {
    background: none; border: none; cursor: pointer;
    padding: 4px; border-radius: 6px; color: var(--muted);
    display: flex; align-items: center;
  }
  .menu-btn:hover { background: color-mix(in srgb, var(--primary) 10%, transparent); }
  .dropdown {
    position: absolute; right: 0; top: 28px; z-index: 50;
    background: var(--surface); border: 1px solid var(--divider);
    border-radius: 10px; padding: 6px 0; min-width: 180px;
    box-shadow: 0 8px 24px rgba(0,0,0,.18);
  }
  .dropdown-item {
    display: flex; align-items: center; gap: 8px;
    width: 100%; text-align: left; background: none; border: none;
    padding: 9px 14px; font-size: 13px; cursor: pointer; color: var(--on-bg);
    font-family: inherit;
  }
  .dropdown-item:hover { background: color-mix(in srgb, var(--primary) 8%, transparent); }
  .dropdown-item.danger { color: var(--error); }
  .dropdown-sep { border: none; border-top: 1px solid var(--divider); margin: 4px 0; }

  .card-body { margin-bottom: 6px; }
  .category-chip {
    display: inline-block; font-size: 11px; font-weight: 600;
    background: color-mix(in srgb, var(--primary) 12%, transparent);
    color: var(--primary);
    padding: 2px 8px; border-radius: 20px; margin-bottom: 6px;
  }
  .post-title { font-size: 16px; font-weight: 700; margin: 0 0 6px; color: var(--on-bg); }
  .post-text { font-size: 15px; line-height: 22px; margin: 0; white-space: pre-wrap; color: var(--on-bg); }
  .post-text.clamped { display: -webkit-box; -webkit-line-clamp: 5; -webkit-box-orient: vertical; overflow: hidden; }
  .read-more {
    background: none; border: none; color: var(--primary); font-size: 13px;
    cursor: pointer; padding: 0; margin-top: 4px; font-weight: 600; font-family: inherit;
  }
  .post-img { width: 100%; border-radius: 14px; margin-top: 10px; object-fit: cover; max-height: 360px; }

  .repost-embed {
    border: 1px solid var(--divider); border-radius: 16px;
    padding: 12px 14px; margin-top: 8px; cursor: pointer;
  }
  .repost-embed:hover { background: color-mix(in srgb, var(--primary) 5%, transparent); }
  .repost-label { font-size: 11px; font-weight: 700; color: var(--primary); margin-bottom: 6px; }
  .repost-author-row { display: flex; align-items: center; gap: 6px; margin-bottom: 4px; }
  .repost-author-name { font-size: 12px; font-weight: 600; color: var(--on-bg); }
  .repost-text { font-size: 13px; color: var(--muted); margin: 0; }
  .repost-title { font-size: 13px; font-weight: 700; margin: 4px 0 0; color: var(--on-bg); }

  .card-actions { display: flex; align-items: center; gap: 2px; margin-top: 2px; margin-left: -8px; margin-right: -6px; }
  .card-actions .spacer { flex: 1; }
  .action-btn {
    display: inline-flex; align-items: center; gap: 5px;
    background: none; border: none; cursor: pointer;
    color: var(--muted); font-size: 13px; font-weight: 500;
    min-width: 36px; height: 36px; padding: 0 8px; border-radius: 18px;
    justify-content: center; transition: color .15s, background .15s; font-family: inherit;
  }
  .action-btn:hover { color: var(--primary); background: color-mix(in srgb, var(--primary) 9%, transparent); }
  .action-btn.saved { color: #F59E0B; }   /* Android: kaydedilince Amber */
</style>
