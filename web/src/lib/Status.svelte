<script lang="ts">
  import { HttpError } from './api'
  let { error = undefined }: { error?: unknown } = $props()
</script>

{#if error === undefined}
  <p class="muted" role="status">Loading</p>
{:else if error instanceof HttpError && error.status === 404}
  <p role="alert">This account does not exist, or it has no events yet. <a href="/">See all declining accounts</a></p>
{:else}
  <p role="alert">
    The data could not be loaded. Check your connection, then
    <button type="button" onclick={() => location.reload()}>reload the page</button>
  </p>
{/if}

<style>
  p { padding: 2rem 0; }
  button { font: inherit; color: inherit; background: none; border: 0; padding: 0; text-decoration: underline; cursor: pointer; }
</style>
