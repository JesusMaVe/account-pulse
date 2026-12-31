<script lang="ts">
  import { Button } from '@ui-sdk/svelte/button'
  import { HttpError } from './api'
  let { error = undefined }: { error?: unknown } = $props()
</script>

{#if error === undefined}
  <p class="muted loading" role="status">Loading</p>
{:else if error instanceof HttpError && error.status === 404}
  <p role="alert">This account does not exist, or it has no events yet. <a href="/">See all declining accounts</a></p>
{:else}
  <div role="alert">
    <p>The data could not be loaded. Check your connection and try again.</p>
    <Button onclick={() => location.reload()}>Reload the page</Button>
  </div>
{/if}

<style>
  p { padding: 2rem 0; }
  div p { padding-bottom: 1rem; }
  /* Most loads finish before this shows, so it does not flash. */
  .loading { animation: appear 150ms ease 300ms backwards; }
  @keyframes appear { from { opacity: 0; } }
</style>
