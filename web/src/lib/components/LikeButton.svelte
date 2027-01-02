<script lang="ts">
  import { shortNum } from '$lib/models/util';

  interface Props {
    liked:  boolean;
    count:  number;
    onclick?: () => void;
  }
  let { liked, count, onclick }: Props = $props();
</script>

<button
  class="like-btn"
  class:liked
  onclick={onclick}
  aria-label={liked ? 'Beğeniyi kaldır' : 'Beğen'}
>
  <svg viewBox="0 0 24 24" fill={liked ? 'currentColor' : 'none'} stroke="currentColor" stroke-width="2">
    <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"/>
  </svg>
  {#if count > 0}<span>{shortNum(count)}</span>{/if}
</button>

<style>
  .like-btn {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    background: none;
    border: none;
    cursor: pointer;
    color: var(--muted);
    font-size: 13px;
    font-weight: 500;
    min-width: 36px; height: 36px; padding: 0 8px;
    justify-content: center;
    border-radius: 18px;
    transition: color .15s, background .15s;
    font-family: inherit;
  }
  .like-btn:hover { color: #FF3A5C; background: color-mix(in srgb, #FF3A5C 9%, transparent); }
  .like-btn.liked  { color: #FF3A5C; }
  .like-btn.liked svg { animation: pop .25s ease; }
  @keyframes pop { 40% { transform: scale(1.25); } }
  svg { width: 22px; height: 22px; }
</style>
