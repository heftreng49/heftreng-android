<svelte:head>
  <!-- Global fallback meta — sayfa özel meta ile override edilir -->
  <meta name="theme-color" content="#c9a84c" />
  <meta property="og:site_name"   content="Heft Reng Kurdî" />
  <meta property="og:type"        content="website" />
  <meta property="og:image"       content="https://heftrengkurdi.com/og-default.png" />
  <meta property="og:image:width"  content="1200" />
  <meta property="og:image:height" content="630" />
  <meta name="twitter:card"       content="summary_large_image" />
  <meta name="twitter:site"       content="@heftreng" />
  {#if noindex}<meta name="robots" content="noindex, nofollow" />{/if}
  {#if !ownCanonical && !noindex}<link rel="canonical" href={canonical} />{/if}
  <meta name="twitter:image"      content="https://heftrengkurdi.com/og-default.png" />
</svelte:head>

<script lang="ts">
  import '../app.css';
  import { onMount } from 'svelte';
  import { initCapacitorPush } from '$lib/services/capacitor-push-init';
  import { page } from '$app/stores';

  // ── SEO: kanonik adres + özel sayfalar için noindex ───────────────────────
  const NO_INDEX = ['/admin', '/messages', '/settings', '/compose', '/notifications', '/saved', '/archived', '/login', '/register'];
  const noindex = $derived(NO_INDEX.some(p => $page.url.pathname === p || $page.url.pathname.startsWith(p + '/')));
  // Profil sayfaları kendi kanonik adresini (kullanıcı adıyla) kendileri yazar
  const ownCanonical = $derived(($page.route.id ?? '').startsWith('/profile') || $page.route.id === '/[username]');
  const canonical = $derived(
    'https://heftrengkurdi.com' + ($page.url.pathname === '/' ? '' : $page.url.pathname.replace(/\/$/, ''))
  );
  import { initAuthListener, signOut } from '$lib/services/auth.service';
  import { currentUser, authLoading } from '$lib/stores/auth';
  import { syncUsernameToSupabase } from '$lib/services/profile.service';
  import { theme, applyTheme } from '$lib/store/theme';
  import { listenNotifications } from '$lib/services/notification.service';
  import {
    conversations, startConversationsListener, stopConversationsListener,
  } from '$lib/stores/conversations.store';
  import { getTheme } from '$lib/services/settings.service';
  import { unreadNotifCount, unreadMsgCount } from '$lib/stores/ui.store';
  import { lang, strings as s } from '$lib/i18n/strings';
  import Toast from '$lib/components/Toast.svelte';
  import IosPwaBanner from '$lib/components/IosPwaBanner.svelte';

  let { children } = $props();

  // ── "Uygulamada Aç" banner ─────────────────────────────────────────────────
  // Android mobil tarayıcısında uygulama yüklüyse intent:// şemasıyla açar,
  // yoksa Play Store'a yönlendirir. iOS ve masaüstü tarayıcılarda gösterilmez.
  let showAppBanner = $state(false);
  let appBannerDismissed = $state(false);

  onMount(() => {
    initCapacitorPush();
    const isAndroid = /Android/i.test(navigator.userAgent);
    const dismissed = sessionStorage.getItem('hf_banner_dismissed') === '1';
    showAppBanner = isAndroid && !dismissed;
  });

  function dismissBanner() {
    appBannerDismissed = true;
    showAppBanner = false;
    sessionStorage.setItem('hf_banner_dismissed', '1');
  }

  function openInApp() {
    // intent:// şeması — uygulama varsa açar, yoksa Play Store'a yönlendirir
    const path = window.location.pathname + window.location.search;
    const intentUrl =
      `intent://heftrengkurdi.com${path}#Intent;` +
      `scheme=https;` +
      `package=com.heftreng.app;` +
      `S.browser_fallback_url=https://play.google.com/store/apps/details?id=com.heftreng.app;` +
      `end`;
    window.location.href = intentUrl;
  }

  const hideNavRoutes = ['/login', '/register'];
  let showBottomNav = $derived(!hideNavRoutes.includes($page.url.pathname));

  // Giriş gerektiren sayfalar — authLoading true iken içerik gösterme
  const authRequiredRoutes = [
    '/feed', '/notifications', '/messages', '/saved',
    '/settings', '/compose', '/profile', '/people', '/search',
    '/post', '/admin',
  ];
  const isAuthRequired = $derived(
    authRequiredRoutes.some(r => $page.url.pathname.startsWith(r))
  );
  // authLoading biterken kısa süre içerik gösterme
  const showContent = $derived(!($authLoading && isAuthRequired));
  let currentPath   = $derived($page.url.pathname);

  let drawerOpen = $state(false);

  // Yazma ekranı tam ekran: telefonda üst çubuk ve alt bar gizlenir
  $effect(() => {
    document.body.classList.toggle('full-compose', $page.url.pathname.startsWith('/compose'));
    return () => document.body.classList.remove('full-compose');
  });

  // Üst çubuk: aşağı kaydırınca gizlenir, yukarı kaydırınca geri gelir (Android'deki gibi)
  let hdrHidden = $state(false);
  let lastY = 0;
  $effect(() => {
    document.body.classList.toggle('hdr-hidden', hdrHidden);
    return () => document.body.classList.remove('hdr-hidden');
  });
  onMount(() => {
    const onScroll = () => {
      const y = window.scrollY;
      if (y < 80) hdrHidden = false;
      else if (y > lastY + 6) hdrHidden = true;
      else if (y < lastY - 6) hdrHidden = false;
      lastY = y;
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  });

  // Geniş ekranda (≥1024px) drawer sabit yan menü olur; gövdeye sol boşluk verilir
  $effect(() => {
    document.body.classList.toggle('has-side', showBottomNav);
    return () => document.body.classList.remove('has-side');
  });

  function isActive(path: string): boolean {
    if (path === '/feed') return currentPath === '/feed' || currentPath === '/';
    if (path === '/profile') return currentPath.startsWith('/profile');
    return currentPath.startsWith(path);
  }

  function closeDrawer() { drawerOpen = false; }

  async function handleSignOut() {
    closeDrawer();
    await signOut();
    window.location.href = '/login';
  }

  function setTheme(mode: string) {
    theme.update(t => ({ ...t, mode }));
    applyTheme($theme.variant, mode);
  }

  let unsubNotifs: (() => void) | null = null;
  let unsubConvBadge: (() => void) | null = null;

  onMount(() => {
    initCapacitorPush();
    // Tema
    const saved = getTheme();
    applyTheme(saved.variant, saved.mode);
    // Dil — HTML lang attribute'unu ayarla
    const savedLang = localStorage.getItem('hf_lang') ?? 'tr';
    lang.set(savedLang);

    // Sistem modu değişimini canlı dinle
    const mq = window.matchMedia('(prefers-color-scheme: dark)');
    const onSystemChange = () => {
      const t = getTheme();
      if (t.mode === 'system') applyTheme(t.variant, 'system');
    };
    mq.addEventListener('change', onSystemChange);

    const unsubAuth = initAuthListener();

    // Konuşma listesi tek yerden (conversations.store) geliyor; rozet
    // sayısını da aynı veriden türetiyoruz — ikinci bir listener açmıyoruz.
    unsubConvBadge = conversations.subscribe(convs => {
      unreadMsgCount.set(convs.reduce((s: number, cv: any) => s + (cv.unread ?? 0), 0));
    });

    // currentUser değişince realtime listener'ları yeniden başlat
    const unsubStore = currentUser.subscribe(user => {
      // Giriş yapınca username'i Supabase'e yaz — profil linki çözümlemesi için
      if (user?.uid) {
        const username = (user as any).username?.trim().toLowerCase() ?? '';
        if (username) {
          syncUsernameToSupabase(user.uid, username, user.displayName ?? '', user.photoURL ?? '').catch(() => {});
        }
      }
      unsubNotifs?.(); unsubNotifs = null;
      if (!user) { unreadNotifCount.set(0); stopConversationsListener(); return; }

      unsubNotifs = listenNotifications(user.uid, (notifs) => {
        unreadNotifCount.set(notifs.filter((n: any) => !n.read).length);
      });
      startConversationsListener(user.uid);
    });

    return () => {
      unsubAuth(); unsubStore(); unsubNotifs?.(); unsubConvBadge?.();
      stopConversationsListener();
      mq.removeEventListener('change', onSystemChange);
    };
  });

  // Auth durumuna göre drawer nav öğeleri
  const guestNav  = $derived([
    { icon: 'feed',     label: s.navFeed($lang),    href: '/feed' },
    { icon: 'library',  label: s.navLibrary($lang), href: '/library' },
  ]);

  const authNav = $derived([
    { icon: 'feed',     label: s.navFeed($lang),      href: '/feed' },
    { icon: 'search',   label: s.navSearch($lang),    href: '/search' },
    { icon: 'library',  label: s.navLibrary($lang),   href: '/library' },
    { icon: 'kurdi',    label: s.navKurdi($lang),     href: '/kurdi' },
    { icon: 'notif',    label: s.navNotifs($lang),    href: '/notifications',
      badge: $unreadNotifCount },
    { icon: 'message',  label: s.navMessages($lang),  href: '/messages',
      badge: $unreadMsgCount },
    { icon: 'saved',    label: s.savedPosts($lang),   href: '/saved' },
    { icon: 'settings', label: s.navSettings($lang),  href: '/settings' },
  ]);

  const navGrid = $derived($currentUser ? authNav : guestNav);

  const VARIANTS = $derived([
    { key: 'charcoal', label: s.themeCharcoal($lang), color: '#4A6FFF' },
    { key: 'book',     label: s.themeBook($lang),     color: '#8B5E2C' },
    { key: 'forest',   label: s.themeForest($lang),   color: '#2E7D32' },
    { key: 'ocean',    label: s.themeOcean($lang),    color: '#0077B6' },
    { key: 'sunset',   label: s.themeSunset($lang),   color: '#C0305A' },
    { key: 'mono',     label: s.themeMonochrome($lang),color: '#444444' },
  ]);
</script>

<!-- "Uygulamada Aç" banner — yalnızca Android mobil tarayıcıda görünür -->
{#if showAppBanner && !appBannerDismissed}
  <div class="app-banner">
    <button class="app-banner-close" onclick={dismissBanner} aria-label="Kapat">✕</button>
    <div class="app-banner-info">
      <div class="app-banner-icon">H</div>
      <div>
        <div class="app-banner-title">Heft Reng Kurdî</div>
        <div class="app-banner-sub">{$lang === 'ku' ? 'Di sepanê de veke' : 'Uygulamada daha iyi deneyim'}</div>
      </div>
    </div>
    <button class="app-banner-btn" onclick={openInApp}>
      {$lang === 'ku' ? 'Veke' : 'Aç'}
    </button>
  </div>
{/if}

<!-- Global header (drawer açma + logo) -->
{#if showBottomNav}
  <header class="global-header" class:hdr-hidden={hdrHidden}>
    <button class="hdr-hamburger" onclick={() => drawerOpen = !drawerOpen} aria-label="Menü">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="20" height="20">
        <line x1="3" y1="6" x2="21" y2="6"/>
        <line x1="3" y1="12" x2="21" y2="12"/>
        <line x1="3" y1="18" x2="21" y2="18"/>
      </svg>
    </button>
    <a href="/feed" class="hdr-logo" aria-label="Heft Reng Kurdî">Heft Reng Kurdî</a>

    <div class="hdr-actions">
      <a href="/search" class="hdr-icon" aria-label="Ara">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="21" height="21"><circle cx="11" cy="11" r="8"/><line x1="21" y1="21" x2="16.65" y2="16.65"/></svg>
      </a>
      {#if $currentUser}
        <a href="/notifications" class="hdr-icon badge-wrap" aria-label="Bildirimler">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="21" height="21"><path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/></svg>
          {#if $unreadNotifCount > 0}<span class="badge">{$unreadNotifCount > 99 ? '99+' : $unreadNotifCount}</span>{/if}
        </a>
        <a href="/messages" class="hdr-icon badge-wrap" aria-label="Mesajlar">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="21" height="21"><path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/></svg>
          {#if $unreadMsgCount > 0}<span class="badge">{$unreadMsgCount > 99 ? '99+' : $unreadMsgCount}</span>{/if}
        </a>
        <a href="/profile/{$currentUser.username?.trim() || $currentUser.uid}" class="hdr-icon hdr-avatar" aria-label={s.navProfile($lang)}>
          {#if $currentUser.photoURL}
            <img src={$currentUser.photoURL} alt="" />
          {:else}
            <span>{($currentUser.displayName ?? '?')[0].toUpperCase()}</span>
          {/if}
        </a>
      {/if}
    </div>
  </header>
{/if}

<!-- Drawer backdrop -->
{#if drawerOpen}
  <div class="drawer-backdrop" onclick={closeDrawer} onkeydown={(e) => e.key === "Escape" && closeDrawer()} role="button" tabindex="-1" aria-label="Kapat"></div>
{/if}

<!-- Sol Drawer -->
<aside class="drawer" class:open={drawerOpen}>
  <div class="drawer-inner">

    <!-- Logo -->
    <div class="dr-logo">Heft Reng Kurdî</div>

    <!-- Profil özeti veya Giriş Yap -->
    {#if $currentUser}
      <a href="/profile/{$currentUser.username?.trim() || $currentUser.uid}" class="dr-profile" onclick={closeDrawer}>
        <div class="dr-av">
          {#if $currentUser.photoURL}
            <img src={$currentUser.photoURL} alt="" />
          {:else}
            <span>{($currentUser.displayName ?? '?')[0].toUpperCase()}</span>
          {/if}
        </div>
        <div class="dr-profile-info">
          <span class="dr-name">{$currentUser.displayName ?? 'Kullanıcı'}</span>
          <span class="dr-email">{$currentUser.email ?? ''}</span>
        </div>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="16" height="16" style="color:var(--muted)"><polyline points="9 18 15 12 9 6"/></svg>
      </a>
    {:else}
      <a href="/login" class="dr-login-btn" onclick={closeDrawer}>
        {s.login($lang)}
      </a>
    {/if}

    <div class="dr-divider"></div>

    <!-- 3'lü navigasyon grid -->
    <div class="dr-grid">
      {#each navGrid as item}
        <a
          href={item.href}
          class="dr-grid-item"
          class:dr-active={isActive(item.href)}
          onclick={closeDrawer}
        >
          <div class="dr-grid-icon-wrap">
            <!-- Feed -->
            {#if item.icon === 'feed'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><path d="M3 3h18v2H3zm0 4h18v2H3zm0 4h18v2H3zm0 4h12v2H3z"/></svg>
            {:else if item.icon === 'search'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><circle cx="11" cy="11" r="8"/><line x1="21" y1="21" x2="16.65" y2="16.65"/></svg>
            {:else if item.icon === 'library'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"/><path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"/></svg>
            {:else if item.icon === 'kurdi'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><path d="M5 8l6 6"/><path d="M4 14l6-6 2-3"/><path d="M2 5h12"/><path d="M7 2h1"/><path d="M22 22l-5-10-5 10"/><path d="M14 18h6"/></svg>
            {:else if item.icon === 'notif'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/></svg>
            {:else if item.icon === 'message'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/></svg>
            {:else if item.icon === 'saved'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><path d="M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z"/></svg>
            {:else if item.icon === 'settings'}
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="22" height="22"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.68 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9 4.68a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 2.83l-.06.06A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>
            {/if}
            {#if item.badge && item.badge > 0}
              <span class="dr-badge">{item.badge > 9 ? '9+' : item.badge}</span>
            {/if}
          </div>
          <span>{item.label}</span>
        </a>
      {/each}
    </div>

    <div class="dr-divider"></div>

    <!-- Karanlık / Açık / Sistem -->
    <div class="dr-section-label">
      <svg viewBox="0 0 24 24" fill="none" stroke="#F59E0B" stroke-width="2" width="14" height="14"><circle cx="12" cy="12" r="5"/><line x1="12" y1="1" x2="12" y2="3"/><line x1="12" y1="21" x2="12" y2="23"/><line x1="4.22" y1="4.22" x2="5.64" y2="5.64"/><line x1="18.36" y1="18.36" x2="19.78" y2="19.78"/><line x1="1" y1="12" x2="3" y2="12"/><line x1="21" y1="12" x2="23" y2="12"/><line x1="4.22" y1="19.78" x2="5.64" y2="18.36"/><line x1="18.36" y1="5.64" x2="19.78" y2="4.22"/></svg>
      {s.appearance($lang)}
    </div>
    <div class="dr-mode-row">
      {#each [['light', s.lightMode($lang)], ['dark', s.darkMode($lang)], ['system', s.systemMode($lang)]] as [mode, label]}
        <button
          class="theme-chip"
          class:selected={$theme.mode === mode}
          onclick={() => setTheme(mode)}
        >{label}</button>
      {/each}
    </div>

    <!-- Renk teması -->
    <div class="dr-variant-grid">
      {#each VARIANTS as v}
        <button
          class="dr-variant-btn"
          class:dr-variant-active={$theme.variant === v.key}
          onclick={() => {
            theme.set({ ...$theme, variant: v.key });
            saveTheme($theme.mode, v.key);
          }}
        >
          <span class="dr-variant-dot" style="background:{v.color}"></span>
          <span class="dr-variant-name">{v.label}</span>
        </button>
      {/each}
    </div>

    <div class="dr-divider"></div>

    <!-- Dil seçimi -->
    <div class="dr-section-label">
      <svg viewBox="0 0 24 24" fill="none" stroke="#F59E0B" stroke-width="2" width="14" height="14"><path d="M5 8l6 6"/><path d="M4 14l6-6 2-3"/><path d="M2 5h12"/><path d="M7 2h1"/><path d="M22 22l-5-10-5 10"/><path d="M14 18h6"/></svg>
      {s.language($lang)}
    </div>
    <div class="dr-lang-row">
      <button class="dr-lang-btn" class:dr-lang-active={$lang === 'tr'} onclick={() => { lang.set('tr'); closeDrawer(); }}>
        🇹🇷 Türkçe
      </button>
      <button class="dr-lang-btn" class:dr-lang-active={$lang === 'ku'} onclick={() => { lang.set('ku'); closeDrawer(); }}>
        ☀️ Kurmancî
      </button>
      <button class="dr-lang-btn" class:dr-lang-active={$lang === 'zza'} onclick={() => { lang.set('zza'); closeDrawer(); }}>
        ☀️ Zazakî
      </button>
      <button class="dr-lang-btn" class:dr-lang-active={$lang === 'ckb'} onclick={() => { lang.set('ckb'); closeDrawer(); }}>
        ☀️ Soranî
      </button>
    </div>

    <div class="dr-divider"></div>

    <!-- Uygulamayı paylaş -->
    <button class="dr-share" onclick={() => {
      closeDrawer();
      if (navigator.share) navigator.share({ title: 'Heft Reng Kurdî', url: 'https://heftrengkurdi.com' });
      else navigator.clipboard.writeText('https://heftrengkurdi.com');
    }}>
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18"><circle cx="18" cy="5" r="3"/><circle cx="6" cy="12" r="3"/><circle cx="18" cy="19" r="3"/><line x1="8.59" y1="13.51" x2="15.42" y2="17.49"/><line x1="15.41" y1="6.51" x2="8.59" y2="10.49"/></svg>
      {$lang === 'ku' ? 'Serîlêdanê parve bike' : 'Uygulamayı Paylaş'}
    </button>

    <!-- Çıkış -->
    {#if $currentUser}
      <button class="dr-signout" onclick={handleSignOut}>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18"><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><polyline points="16 17 21 12 16 7"/><line x1="21" y1="12" x2="9" y2="12"/></svg>
        {s.logout($lang)}
      </button>
    {/if}

  </div>
</aside>

{#if showContent}
  {@render children()}
{:else}
  <!-- authLoading: Firebase oturum kontrol ediliyor -->
  <div class="auth-loading-screen">
    <div class="auth-spinner"></div>
  </div>
{/if}

{#if showBottomNav && $currentUser}
  <nav class="bottom-nav">
    <a href="/feed" class="nav-item" class:active={isActive('/feed')} aria-label={s.navFeed($lang)}>
      {#if isActive('/feed')}
        <svg viewBox="0 0 24 24" fill="currentColor" width="24" height="24"><path d="M3 3h18v2H3zm0 4h18v2H3zm0 4h18v2H3zm0 4h12v2H3z"/></svg>
      {:else}
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="24" height="24"><path d="M3 3h18v2H3zm0 4h18v2H3zm0 4h18v2H3zm0 4h12v2H3z"/></svg>
      {/if}
      <span>{s.navFeed($lang)}</span>
    </a>

    <a href="/library" class="nav-item" class:active={isActive('/library')} aria-label={s.navLibrary($lang)}>
      {#if isActive('/library')}
        <svg viewBox="0 0 24 24" fill="currentColor" width="24" height="24"><path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20V2H6.5A2.5 2.5 0 0 0 4 4.5v15zm2.5-2.5H18v3H6.5A.5.5 0 0 1 6 19.5v0A.5.5 0 0 1 6.5 19z"/></svg>
      {:else}
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="24" height="24"><path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"/><path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"/></svg>
      {/if}
      <span>{s.navLibrary($lang)}</span>
    </a>

    {#if $currentUser}
      <a href="/kurdi" class="nav-item" class:active={isActive('/kurdi')} aria-label={s.navKurdi($lang)}>
        {#if isActive('/kurdi')}
          <svg viewBox="0 0 24 24" fill="currentColor" width="24" height="24"><path d="M12.87 15.07l-2.54-2.51.03-.03c1.74-1.94 2.98-4.17 3.71-6.53H17V4h-7V2H8v2H1v1.99h11.17C11.5 7.92 10.44 9.75 9 11.35 8.07 10.32 7.3 9.19 6.69 8h-2c.73 1.63 1.73 3.17 2.98 4.56l-5.09 5.02L4 19l5-5 3.11 3.11.76-2.04zM18.5 10h-2L12 22h2l1.12-3h4.75L21 22h2l-4.5-12zm-2.62 7l1.62-4.33L19.12 17h-3.24z"/></svg>
        {:else}
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="24" height="24"><path d="M5 8l6 6"/><path d="M4 14l6-6 2-3"/><path d="M2 5h12"/><path d="M7 2h1"/><path d="M22 22l-5-10-5 10"/><path d="M14 18h6"/></svg>
        {/if}
        <span>{s.navKurdi($lang)}</span>
      </a>

      <a href="/profile/{$currentUser.username?.trim() || $currentUser.uid}" class="nav-item nav-profile" class:active={isActive('/profile')} aria-label={s.navProfile($lang)}>
        {#if $currentUser.photoURL}
          <img src={$currentUser.photoURL} alt="" class="nav-avatar" class:active-av={isActive('/profile')} />
        {:else if isActive('/profile')}
          <svg viewBox="0 0 24 24" fill="currentColor" width="24" height="24"><path d="M12 12c2.7 0 4.8-2.1 4.8-4.8S14.7 2.4 12 2.4 7.2 4.5 7.2 7.2 9.3 12 12 12zm0 2.4c-3.2 0-9.6 1.6-9.6 4.8v2.4h19.2v-2.4c0-3.2-6.4-4.8-9.6-4.8z"/></svg>
        {:else}
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="24" height="24"><path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/></svg>
        {/if}
        <span>{s.navProfile($lang)}</span>
      </a>
    {:else}
      <a href="/login" class="nav-item nav-login" aria-label={s.login($lang)}>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" width="24" height="24"><path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4"/><polyline points="10 17 15 12 10 7"/><line x1="15" y1="12" x2="3" y2="12"/></svg>
        <span>{s.login($lang)}</span>
      </a>
    {/if}
  </nav>
{/if}

<Toast />

<style>
/* ── "Uygulamada Aç" Banner ───────────────────────────────────── */
.app-banner {
  position: sticky; top: 0; z-index: 200;
  display: flex; align-items: center; gap: 10px;
  padding: 10px 14px;
  background: var(--surface);
  border-bottom: 1px solid var(--divider);
  box-shadow: 0 2px 8px rgba(0,0,0,0.08);
}
.app-banner-close {
  background: none; border: none; font-size: 14px;
  color: var(--muted); cursor: pointer; padding: 4px; line-height: 1;
  flex-shrink: 0;
}
.app-banner-info {
  display: flex; align-items: center; gap: 10px; flex: 1; min-width: 0;
}
.app-banner-icon {
  width: 40px; height: 40px; border-radius: 10px;
  background: var(--primary); color: #fff;
  display: flex; align-items: center; justify-content: center;
  font-size: 18px; font-weight: 900; flex-shrink: 0;
}
.app-banner-title { font-size: 13px; font-weight: 700; color: var(--on-bg); }
.app-banner-sub   { font-size: 11px; color: var(--muted); }
.app-banner-btn {
  padding: 8px 16px; border-radius: 99px;
  background: var(--primary); color: #fff;
  border: none; font-size: 13px; font-weight: 700;
  cursor: pointer; flex-shrink: 0; font-family: inherit;
  transition: opacity 0.15s;
}
.app-banner-btn:hover { opacity: 0.88; }

/* Auth loading */
.auth-loading-screen {
  min-height: 100dvh; display: flex;
  align-items: center; justify-content: center;
  background: var(--bg);
}
.auth-spinner {
  width: 36px; height: 36px;
  border: 3px solid color-mix(in srgb, var(--primary) 25%, transparent);
  border-top-color: var(--primary);
  border-radius: 50%;
  animation: auth-spin 0.7s linear infinite;
}
@keyframes auth-spin { to { transform: rotate(360deg); } }

/* ── Bottom Nav — Android'deki gibi yüzen hap, etiketsiz ────────── */
.bottom-nav {
  position: fixed; left: 50%; transform: translateX(-50%);
  bottom: calc(10px + env(safe-area-inset-bottom));
  width: calc(100% - 56px); max-width: 420px;
  height: 54px;
  background: color-mix(in srgb, var(--surface) 97%, transparent);
  border: none; border-radius: 32px;
  box-shadow: 0 6px 20px rgba(0,0,0,0.22);
  display: flex; align-items: center; justify-content: space-around;
  z-index: 100; padding: 0 4px;
}
.nav-item {
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  gap: 2px; color: var(--muted); text-decoration: none;
  height: 100%; padding: 0 8px; flex: 1; border-radius: 28px;
  transition: color 0.15s; position: relative;
}
.nav-item span { display: none; }
.nav-item.active { color: var(--primary); }
.nav-item:hover  { color: var(--on-bg); }
.nav-item.active:hover { color: var(--primary); }
.nav-item.nav-login { color: var(--primary); }
.nav-avatar { width: 28px; height: 28px; border-radius: 50%; object-fit: cover; border: 1.5px solid transparent; }
.nav-avatar.active-av { border-color: var(--primary); }
.nav-profile.active::after {
  content: ''; position: absolute; bottom: 5px; left: 50%; transform: translateX(-50%);
  width: 4px; height: 4px; border-radius: 50%; background: var(--primary);
}

/* ── Global Header — Android TopAppBar gibi ───────────────────── */
.global-header {
  position: sticky; top: 0; left: 0; right: 0;
  height: 56px;
  background: var(--bg);
  border-bottom: none;
  display: flex; align-items: center; gap: 4px;
  padding: 0 8px 0 6px;
  z-index: 100;
  max-width: 100%;
  transition: transform 0.22s ease;
}
.global-header.hdr-hidden { transform: translateY(-100%); }
.hdr-hamburger {
  width: 36px; height: 36px; border-radius: 50%;
  background: none; border: none;
  display: flex; align-items: center; justify-content: center;
  color: var(--on-bg); cursor: pointer; flex-shrink: 0;
  transition: background 0.15s;
}
.hdr-hamburger:hover { background: var(--surface-var); }
.hdr-logo {
  font-size: 18px; font-weight: 800; color: var(--primary);
  font-family: system-ui, sans-serif; flex: 1; min-width: 0;
  text-decoration: none; display: block; padding-left: 6px;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}
.hdr-actions { display: flex; align-items: center; gap: 0; }
.hdr-icon {
  width: 40px; height: 40px; border-radius: 50%;
  display: flex; align-items: center; justify-content: center;
  color: var(--on-bg); text-decoration: none;
  transition: background 0.15s; position: relative;
}
.hdr-icon:hover { background: var(--surface-var); }
.hdr-avatar { overflow: hidden; }
.hdr-avatar img, .hdr-avatar span {
  width: 30px; height: 30px; border-radius: 50%; object-fit: cover;
  background: var(--surface-var); display: flex; align-items: center; justify-content: center;
  font-size: 13px; font-weight: 700; color: var(--on-bg);
}
.badge-wrap { position: relative; }
.badge {
  position: absolute; top: -4px; right: -5px;
  min-width: 16px; height: 16px; border-radius: 8px;
  background: #ef4444; color: #fff;
  font-size: 9px; font-weight: 700;
  display: flex; align-items: center; justify-content: center;
  padding: 0 3px; border: 1.5px solid var(--bg);
  pointer-events: none;
}

/* ── Drawer backdrop ──────────────────────────────────────────── */
.drawer-backdrop {
  position: fixed; inset: 0; background: rgba(0,0,0,0.45);
  z-index: 250; backdrop-filter: blur(2px);
}

/* ── Drawer ───────────────────────────────────────────────────── */
.drawer {
  position: fixed; top: 0; left: 0; bottom: 0;
  width: min(300px, 85vw);
  background: var(--surface);
  z-index: 260;
  transform: translateX(-100%);
  transition: transform 0.28s cubic-bezier(.4,0,.2,1);
  display: flex; flex-direction: column;
  box-shadow: 4px 0 24px rgba(0,0,0,0.15);
}
.drawer.open { transform: translateX(0); }

.drawer-inner {
  flex: 1; overflow-y: auto;
  padding: 20px 16px;
  padding-top: max(20px, env(safe-area-inset-top));
  padding-bottom: max(20px, env(safe-area-inset-bottom));
  display: flex; flex-direction: column; gap: 0;
}


/* Profil */
.dr-profile {
  display: flex; align-items: center; gap: 12px;
  padding: 10px; border-radius: 14px; text-decoration: none;
  transition: background 0.15s; margin-bottom: 12px;
}
.dr-profile:hover { background: var(--surface-var); }
.dr-av {
  width: 46px; height: 46px; border-radius: 50%;
  background: var(--surface-var); overflow: hidden; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  font-size: 18px; font-weight: 700; color: var(--on-bg);
}
.dr-av img { width: 100%; height: 100%; object-fit: cover; }
.dr-profile-info { flex: 1; min-width: 0; }
.dr-name { display: block; font-size: 14px; font-weight: 700; color: var(--on-bg); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.dr-email { display: block; font-size: 11px; color: var(--muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.dr-login-btn { display: block; text-align: center; padding: 12px; border-radius: 12px; background: var(--primary); color: #fff; font-weight: 700; font-size: 14px; text-decoration: none; margin-bottom: 12px; }

/* Divider */
.dr-divider { height: 1px; background: var(--divider); margin: 8px 0; }

/* 3'lü Grid */
.dr-grid {
  display: grid; grid-template-columns: repeat(3, 1fr);
  border: 1px solid var(--divider); border-radius: 14px;
  overflow: hidden; margin: 8px 0;
  background: var(--surface-var);
}
.dr-grid-item {
  display: flex; flex-direction: column; align-items: center;
  gap: 5px; padding: 14px 4px; text-decoration: none;
  color: var(--on-bg); font-size: 10px; font-weight: 500;
  transition: background 0.15s;
  border-right: 0.5px solid var(--divider);
  border-bottom: 0.5px solid var(--divider);
}
.dr-grid-item:nth-child(3n) { border-right: none; }
.dr-grid-item:nth-last-child(-n+3) { border-bottom: none; }
.dr-grid-item:hover { background: color-mix(in srgb, var(--primary) 8%, transparent); }
.dr-grid-item.dr-active { color: var(--primary); }
.dr-grid-item.dr-active svg { stroke: var(--primary); }

/* Tema */
.dr-theme { display: flex; align-items: center; gap: 6px; padding: 8px 4px; }
.theme-chip {
  flex: 1; padding: 6px 0; border-radius: 99px; border: none;
  font-size: 11px; font-weight: 500; cursor: pointer;
  background: var(--surface-var); color: var(--muted);
  font-family: inherit; transition: background 0.15s, color 0.15s;
}
.theme-chip.selected { background: var(--primary); color: #fff; font-weight: 700; }

/* Yeni drawer elemanları */
.dr-logo { font-size: 1.3rem; font-weight: 900; color: var(--primary); padding: 4px 0 14px; letter-spacing: -.5px; }
.dr-section-label {
  display: flex; align-items: center; gap: 6px;
  font-size: .7rem; font-weight: 700; color: #F59E0B;
  text-transform: uppercase; letter-spacing: .05em;
  padding: 10px 0 6px;
}
.dr-mode-row { display: flex; gap: 6px; padding-bottom: 10px; }
.dr-variant-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 6px; padding-bottom: 4px; }
.dr-variant-btn {
  display: flex; align-items: center; gap: 6px; padding: 7px 8px; border-radius: 10px;
  border: 1.5px solid var(--divider); background: var(--surface-var);
  cursor: pointer; font-family: inherit; transition: all .15s;
}
.dr-variant-btn.dr-variant-active { border-color: var(--primary); background: color-mix(in srgb, var(--primary) 10%, transparent); }
.dr-variant-dot { width: 14px; height: 14px; border-radius: 50%; flex-shrink: 0; }
.dr-variant-name { font-size: .65rem; font-weight: 600; color: var(--on-bg); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.dr-lang-row { display: flex; gap: 8px; padding-bottom: 4px; }
.dr-lang-row { display: flex; gap: 6px; flex-wrap: wrap; }
.dr-lang-btn {
  flex: 1; padding: 9px 6px; border-radius: 10px; font-size: .8rem; font-weight: 600;
  border: 1.5px solid var(--divider); background: var(--surface-var); color: var(--on-bg);
  cursor: pointer; font-family: inherit; transition: all .15s;
}
.dr-lang-btn.dr-lang-active { border-color: var(--primary); background: color-mix(in srgb, var(--primary) 10%, transparent); color: var(--primary); }
.dr-grid-icon-wrap { position: relative; display: flex; align-items: center; justify-content: center; }
.dr-badge {
  position: absolute; top: -4px; right: -6px; background: var(--error); color: #fff;
  font-size: 8px; font-weight: 700; border-radius: 99px; padding: 1px 4px; line-height: 1.4;
}

/* Paylaş / Çıkış */
.dr-share, .dr-signout {
  display: flex; align-items: center; gap: 12px;
  padding: 12px 10px; border-radius: 12px; width: 100%;
  border: none; background: none; cursor: pointer;
  font-size: 14px; font-family: inherit; transition: background 0.15s;
  text-align: left;
}
.dr-share { color: var(--primary); margin-top: 4px; }
.dr-share:hover { background: color-mix(in srgb, var(--primary) 8%, transparent); }
.dr-signout { color: #ef4444; margin-top: 2px; }
.dr-signout:hover { background: rgba(239,68,68,0.08); }

@media (max-width: 1023px) {
  :global(body.full-compose) .global-header,
  :global(body.full-compose) .bottom-nav { display: none !important; }
}

/* ── Geniş ekran: sol yan menü + ortada akış (Twitter/Instagram web gibi) ─────── */
@media (min-width: 1024px) {
  :global(body.has-side) { padding-left: 280px; }
  :global(body.has-side) .drawer {
    transform: none; width: 280px; z-index: 100;
    box-shadow: none; border-right: 0.5px solid var(--divider);
    transition: none;
  }
  :global(body.has-side) .drawer-backdrop,
  :global(body.has-side) .hdr-hamburger,
  :global(body.has-side) .bottom-nav { display: none !important; }
  :global(body.has-side) .global-header { padding-left: 20px; transform: none; }
  /* 3'lü ikon ızgarası → dikey liste */
  :global(body.has-side) .dr-grid { grid-template-columns: 1fr; border: none; background: transparent; border-radius: 0; margin: 4px 0; }
  :global(body.has-side) .dr-grid-item {
    flex-direction: row; justify-content: flex-start; gap: 16px;
    padding: 12px 14px; font-size: 16px; font-weight: 500;
    border: none; border-radius: 999px;
  }
  :global(body.has-side) .dr-grid-item:hover { background: var(--surface-var); }
  :global(body.has-side) .dr-grid-item.dr-active { font-weight: 700; }
}
</style>
