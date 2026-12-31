<script lang="ts">
  import { change } from './format'
  let { now, before, declining = false }: { now: number; before: number; declining?: boolean } = $props()
  const text = $derived(change(now, before))
</script>

<span class={{ down: text.startsWith('−'), up: text.startsWith('+') || text === 'New', declining }}>{text}</span>

<style>
  span { color: var(--ink-2); font-variant-numeric: tabular-nums; white-space: nowrap; }
  .up { color: var(--good); }
  .down { color: var(--alert); }
  .declining { font-weight: 650; background: var(--alert-wash); padding: 0.125rem 0.5rem; margin-right: -0.5rem; border-radius: 6px; }
</style>
