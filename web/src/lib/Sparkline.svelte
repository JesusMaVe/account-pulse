<script lang="ts">
  // The numbers are in the row, so this is hidden from screen readers.
  let { values, declining }: { values: number[]; declining: boolean } = $props()
  const top = $derived(Math.max(1, ...values))
  const points = $derived(values.map((v, i) => [3 + (i * 90) / (values.length - 1), 25 - (v / top) * 22]))
</script>

<svg width="96" height="28" aria-hidden="true" class={{ declining }}>
  <polyline points={points.map((p) => p.join()).join(' ')} />
  <circle cx={points.at(-1)![0]} cy={points.at(-1)![1]} r="2.5" />
</svg>

<style>
  svg { display: block; color: var(--ink-2); }
  .declining { color: var(--alert); }
  polyline { fill: none; stroke: currentColor; stroke-width: 1.75; stroke-linejoin: round; stroke-linecap: round; }
  circle { fill: currentColor; }
</style>
