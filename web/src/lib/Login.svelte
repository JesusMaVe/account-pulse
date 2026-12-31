<script lang="ts">
  import { Button } from '@ui-sdk/svelte/button'
  import { Field, FieldLabel } from '@ui-sdk/svelte/field'
  import { Input } from '@ui-sdk/svelte/input'
  import { HttpError } from './http'
  import { session } from './session.svelte'

  let { demo }: { demo: boolean } = $props()
  let email = $state('')
  let password = $state('')
  let pending = $state(false)
  let problem = $state('')

  async function attempt(action: () => Promise<void>) {
    pending = true
    problem = ''
    try {
      await action()
    } catch (error) {
      const status = error instanceof HttpError ? error.status : 0
      problem = status === 401 ? 'The email or the password is wrong.'
        : status === 429 ? `Too many attempts. Wait ${(error as HttpError).retryAfter || 1} s and try again.`
        : 'Signing in failed. Check your connection and try again.'
    } finally {
      pending = false
    }
  }

  function submit(event: SubmitEvent) {
    event.preventDefault()
    if (!pending) attempt(() => session.signIn(email, password))
  }
</script>

<div class="login">
  <h1>See which customers are leaving before they tell you</h1>
  {#if demo}
    <section>
      <p class="muted">The demo has simulated data from a B2B product. It needs no account.</p>
      <Button class="primary" disabled={pending} onclick={() => attempt(session.openDemo)}>Open the demo</Button>
    </section>
  {/if}
  <form onsubmit={submit} aria-label="Sign in">
    <h2>{demo ? 'Or sign in to your workspace' : 'Sign in to your workspace'}</h2>
    <Field name="email">
      <FieldLabel>Email</FieldLabel>
      <Input type="email" required autocomplete="username" bind:value={email} />
    </Field>
    <Field name="password">
      <FieldLabel>Password</FieldLabel>
      <Input type="password" required autocomplete="current-password" bind:value={password} />
    </Field>
    <Button type="submit" class={demo ? '' : 'primary'} disabled={pending}>Sign in</Button>
  </form>
  <p class="problem" role="alert">{problem}</p>
</div>

<style>
  .login { max-width: 24rem; margin: clamp(1rem, 8vh, 5rem) auto 0; }
  section { display: grid; gap: 1rem; margin-top: 0.75rem; }
  form { display: grid; gap: 1rem; margin-top: 2rem; padding-top: 1.5rem; border-top: 1px solid var(--line); }
  form :global([data-slot='field']) { display: grid; gap: 0.25rem; }
  form :global([data-slot='field-label']) { font-size: 0.875rem; font-weight: 400; color: var(--ink-2); }
  .login :global(input) { width: 100%; }
  .login :global(.primary) { background: var(--ink); color: var(--surface); border-color: var(--ink); }
  .problem { margin-top: 1rem; min-height: 1.5rem; color: var(--alert); }
</style>
