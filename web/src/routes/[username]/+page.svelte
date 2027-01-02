<!--
  heftrengkurdi.com/{kullaniciadi} — kısa profil adresi.
  SvelteKit'te sabit rotalar (/feed, /login …) bu dinamik rotadan önce eşleşir, bu yüzden
  burası yalnızca başka hiçbir sayfaya uymayan tek segmentli adreslere düşer.
  Profil sayfasının kendisi /profile/[uid] ile aynı bileşendir (uid yerine username parametresini okur).
-->
<script lang="ts">
  import { page } from '$app/stores';
  import Profile from '../profile/[uid]/+page.svelte';
  import { isValidHandle } from '$lib/utils/reserved';

  const handle = $derived(($page.params.username ?? '').toLowerCase());
  const ok     = $derived(isValidHandle(handle));
</script>

<!-- svelte:head üst düzeyde olmalı (if bloğunun içinde olamaz) -->
<svelte:head>
  {#if !ok}
    <title>Sayfa bulunamadı — Heft Reng</title>
    <meta name="robots" content="noindex" />
  {/if}
</svelte:head>

{#if ok}
  <Profile />
{:else}
  <main style="max-width:520px;margin:80px auto;padding:0 20px;text-align:center;color:var(--on-bg)">
    <h1 style="font-size:20px;margin:0 0 8px">Sayfa bulunamadı</h1>
    <p style="color:var(--muted);margin:0 0 18px">Aradığın sayfa yok ya da taşınmış olabilir.</p>
    <a href="/feed" style="color:var(--primary);font-weight:600">Akışa dön →</a>
  </main>
{/if}
