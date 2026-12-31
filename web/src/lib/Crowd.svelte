<script lang="ts">
  // One dot per active end user in the larger period: filled if there are still as many, hollow if lost.
  let { now, before }: { now: number; before: number } = $props()
  const MAX = 60
  const total = $derived(Math.max(now, before))
</script>

{#if total <= MAX}
  <span class="crowd" aria-hidden="true">
    {#each { length: total } as _, i}
      <span class={{ lost: i >= now }}></span>
    {/each}
  </span>
{/if}

<style>
  .crowd { display: flex; flex-wrap: wrap; gap: 4px; max-width: 26rem; }
  .crowd span { width: 12px; height: 12px; border-radius: 50%; background: var(--series); }
  .crowd .lost { background: none; border: 1.5px solid var(--axis); }
</style>
