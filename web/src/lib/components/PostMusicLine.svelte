<!-- Android PostMusicLine karşılığı: adın altında ▶ düğmesi + "♪ Başlık · Sanatçı" + ince ilerleme çubuğu -->
<script lang="ts">
  import { onDestroy } from 'svelte';
  import { playState, toggle, stop } from '$lib/stores/musicPlayer';
  import type { MusicTrack } from '$lib/models/music';

  interface Props { track: MusicTrack; instanceKey: string; onOpen?: () => void; }
  let { track, instanceKey, onOpen }: Props = $props();

  const mine     = $derived($playState.key === instanceKey);
  const playing  = $derived(mine && $playState.playing);
  const loading  = $derived(mine && $playState.loading);
  const failed   = $derived(mine && $playState.failed);
  const progress = $derived(mine ? $playState.progress : 0);

  // Bileşen kaldırılırken kendi çalıyorsa sustur
  onDestroy(() => { if ($playState.key === instanceKey) stop(); });
</script>

<div class="music-line" onclick={(e) => e.stopPropagation()} role="group">
  <button class="mbtn" class:on={playing} aria-label={playing ? 'Duraklat' : 'Oynat'}
    onclick={(e) => { e.stopPropagation(); toggle(instanceKey, track); }}>
    {#if loading}
      <span class="spin"></span>
    {:else if playing}
      <svg viewBox="0 0 24 24" width="12" height="12" fill="currentColor"><rect x="6" y="5" width="4" height="14" rx="1"/><rect x="14" y="5" width="4" height="14" rx="1"/></svg>
    {:else}
      <svg viewBox="0 0 24 24" width="12" height="12" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>
    {/if}
  </button>
  <button class="mtext" onclick={(e) => { e.stopPropagation(); onOpen?.(); }}>
    <span class="note">♪</span>
    <span class="mtitle">{track.title}</span>
    {#if track.artist}<span class="mdot">·</span><span class="martist">{track.artist}</span>{/if}
  </button>
  {#if failed}<span class="mfail">oynatılamıyor</span>{/if}
  {#if progress > 0}<div class="mbar"><div class="mfill" style="width:{progress * 100}%"></div></div>{/if}
</div>

<style>
  .music-line { position: relative; display: flex; align-items: center; gap: 8px; margin-top: 3px; min-width: 0; padding-bottom: 3px; }
  .mbtn {
    flex: none; width: 22px; height: 22px; border-radius: 50%; border: none; cursor: pointer;
    background: color-mix(in srgb, var(--primary) 16%, transparent); color: var(--primary);
    display: inline-flex; align-items: center; justify-content: center; padding: 0;
  }
  .mbtn.on { background: var(--primary); color: #fff; }
  .mtext {
    flex: 1; min-width: 0; display: flex; align-items: center; gap: 4px;
    background: none; border: none; padding: 0; cursor: pointer; font-family: inherit;
    font-size: 12px; color: var(--muted); text-align: left;
  }
  .mtext:hover .mtitle { text-decoration: underline; }
  .note { color: var(--primary); }
  .mtitle { font-weight: 600; color: var(--on-surface); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 55%; }
  .mdot { opacity: .6; }
  .martist { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .mfail { font-size: 11px; color: var(--error); }
  .mbar { position: absolute; left: 30px; right: 0; bottom: 0; height: 2px; background: var(--divider); border-radius: 2px; }
  .mfill { height: 100%; background: var(--primary); border-radius: 2px; transition: width .2s linear; }
  .spin { width: 11px; height: 11px; border-radius: 50%; border: 2px solid currentColor; border-right-color: transparent; animation: sp .7s linear infinite; }
  @keyframes sp { to { transform: rotate(360deg); } }
</style>
