<script lang="ts">
  import type { Snippet } from 'svelte'
  let { label, value, children }: { label: string; value: string; children: Snippet } = $props()
</script>

<div>
  <dt>{label}</dt>
  <dd class="value">{value}</dd>
  <dd class="note">{@render children()}</dd>
</div>

<style>
  div { flex: 1 1 11rem; padding: 1rem 1.25rem; border-left: 1px solid var(--line); margin-left: -1px; }
  dt, .note { color: var(--ink-2); font-size: 0.875rem; }
  dd { margin: 0; }
  .value { font-size: 1.625rem; line-height: 1.35; font-weight: 650; letter-spacing: -0.015em; }
</style>
