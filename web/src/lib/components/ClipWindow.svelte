<!-- Android ClipWindowPicker karşılığı: dalga çubukları üzerinde sabit uzunluklu kayan pencere -->
<script lang="ts">
  import { fmtTime } from '$lib/models/music';

  interface Props {
    totalMs:    number;
    lenMs:      number;
    startMs:    number;                 // bindable
    peaks?:     number[];               // yoksa sahte dalga
    onchange?:  (startMs: number) => void;
  }
  let { totalMs, lenMs, startMs = $bindable(0), peaks, onchange }: Props = $props();

  const BARS = 70;
  const bars = $derived(
    peaks && peaks.length
      ? Array.from({ length: BARS }, (_, i) => peaks![Math.floor((i / BARS) * peaks!.length)] ?? 0.2)
      : Array.from({ length: BARS }, (_, i) => 0.25 + 0.55 * Math.abs(Math.sin(i * 0.9) * Math.cos(i * 0.37)))
  );

  let box: HTMLDivElement | undefined = $state();
  let dragging = false;
  let grabOffsetMs = 0;

  const span   = $derived(Math.max(1, totalMs - lenMs));
  const leftPc = $derived(totalMs > 0 ? (startMs / totalMs) * 100 : 0);
  const widPc  = $derived(totalMs > 0 ? Math.min(100, (lenMs / totalMs) * 100) : 100);

  function msAt(clientX: number): number {
    const r = box!.getBoundingClientRect();
    return Math.max(0, Math.min(1, (clientX - r.left) / r.width)) * totalMs;
  }
  function apply(next: number) {
    const v = Math.round(Math.max(0, Math.min(span, next)));
    if (v !== startMs) { startMs = v; onchange?.(v); }
  }
  function down(e: PointerEvent) {
    if (!box) return;
    box.setPointerCapture(e.pointerId);
    const at = msAt(e.clientX);
    // Pencere içine basıldıysa tutma noktasını koru, dışına basıldıysa pencereyi oraya ortala
    if (at >= startMs && at <= startMs + lenMs) grabOffsetMs = at - startMs;
    else { grabOffsetMs = lenMs / 2; apply(at - grabOffsetMs); }
    dragging = true;
  }
  function move(e: PointerEvent) { if (dragging && box) apply(msAt(e.clientX) - grabOffsetMs); }
  function up()  { dragging = false; }
  function nudge(deltaMs: number) { apply(startMs + deltaMs); }
</script>

<div class="cw">
  <div class="wave" bind:this={box} onpointerdown={down} onpointermove={move} onpointerup={up} onpointercancel={up}
       role="slider" tabindex="0" aria-label="Kesit başlangıcı" aria-valuenow={Math.round(startMs / 1000)}
       onkeydown={(e) => { if (e.key === 'ArrowLeft') nudge(-1000); if (e.key === 'ArrowRight') nudge(1000); }}>
    <div class="bars">
      {#each bars as h, i}
        {@const p = ((i + 0.5) / BARS) * 100}
        <i class:in={p >= leftPc && p <= leftPc + widPc} style="height:{Math.round(h * 100)}%"></i>
      {/each}
    </div>
    <div class="win" style="left:{leftPc}%;width:{widPc}%"></div>
  </div>
  <div class="row">
    <button type="button" class="nb" onclick={() => nudge(-1000)}>−1 sn</button>
    <span class="range">{fmtTime(startMs)} – {fmtTime(startMs + lenMs)} <small>({Math.round(lenMs / 1000)} sn)</small></span>
    <button type="button" class="nb" onclick={() => nudge(1000)}>+1 sn</button>
  </div>
</div>

<style>
  .cw { width: 100%; }
  .wave { position: relative; height: 64px; border-radius: 10px; background: var(--surface-var); overflow: hidden; touch-action: none; cursor: grab; user-select: none; }
  .bars { position: absolute; inset: 6px 4px; display: flex; align-items: center; gap: 2px; }
  .bars i { flex: 1; background: var(--muted); opacity: .45; border-radius: 2px; min-height: 3px; }
  .bars i.in { background: var(--primary); opacity: 1; }
  .win { position: absolute; top: 0; bottom: 0; border: 2px solid var(--primary); border-radius: 8px; background: color-mix(in srgb, var(--primary) 10%, transparent); pointer-events: none; }
  .row { display: flex; align-items: center; justify-content: space-between; margin-top: 8px; gap: 8px; }
  .range { font-size: 13px; font-weight: 600; color: var(--on-bg); font-variant-numeric: tabular-nums; }
  .range small { color: var(--muted); font-weight: 500; }
  .nb { border: 1px solid var(--divider); background: var(--surface); color: var(--on-bg); border-radius: 8px; padding: 5px 10px; font-size: 12px; cursor: pointer; font-family: inherit; }
</style>
