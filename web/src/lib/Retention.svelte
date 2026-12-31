<script lang="ts">
  import {
    Select, SelectContent, SelectItem, SelectItemIndicator, SelectLabel, SelectTrigger, SelectValue,
  } from '@ui-sdk/svelte/select'
  import { api } from './api'
  import { addDays, formatDate, formatNumber, plural } from './format'
  import { resource } from './resource.svelte'
  import { route, setParams } from './router.svelte'
  import Status from './Status.svelte'

  const RANGES = ['12', '26', '52'].map((weeks) => ({ value: weeks, label: `Last ${weeks} weeks` }))
  const weeks = $derived(RANGES.some(({ value }) => value === route.param('weeks')) ? route.param('weeks') : '26')
  const retention = resource(() => api.retention(weeks))
  const cohorts = $derived(retention.data?.filter(({ accounts }) => accounts > 0) ?? [])
  const columns = $derived(Math.max(0, ...cohorts.map((cohort) => cohort.weeks.length - 1)))
  /** Of the accounts whose week number n has ended, the share that was active in it. */
  const averages = $derived(Array.from({ length: columns }, (_, i) => {
    const reached = cohorts.filter((cohort) => cohort.weeks[i + 1]?.ended)
    const total = reached.reduce((sum, { accounts }) => sum + accounts, 0)
    return total ? reached.reduce((sum, cohort) => sum + cohort.weeks[i + 1].accounts, 0) / total : null
  }))
  const percent = (part: number) => `${Math.round(part * 100)}%`
  // The number says it all. The shade, up to a quarter of the ink, only helps to find it.
  const shade = (part: number) => `color-mix(in srgb, var(--ink) ${Math.round(part * 25)}%, var(--surface))`
</script>

<h1>Retention</h1>
<p class="muted period">Accounts that were active again, by weeks since their first event</p>
<div class="filters" role="group" aria-label="Filters">
  <Select items={RANGES} presentation="auto" bind:value={() => weeks, (value) => setParams({ weeks: value ?? '' })}>
    <div class="field">
      <SelectLabel>Accounts that started in the</SelectLabel>
      <SelectTrigger class="wide"><SelectValue /></SelectTrigger>
    </div>
    <SelectContent>
      {#each RANGES as { value, label } (value)}
        <SelectItem {value}>{label}<SelectItemIndicator /></SelectItem>
      {/each}
    </SelectContent>
  </Select>
</div>

{#if retention.error}
  <Status error={retention.error} />
{:else if !retention.data}
  <Status />
{:else if !cohorts.length}
  <p class="muted empty">No account started in these weeks. Try a longer range.</p>
{:else}
  <div aria-busy={retention.pending}>
    <!-- Wider than the screen with many weeks, so the keyboard must be able to scroll it. -->
    <!-- svelte-ignore a11y_no_noninteractive_tabindex -->
    <div class="panel scroll grid" role="region" aria-label="Retention by week" tabindex="0">
      <table aria-label="Retention by week">
        <thead>
          <tr>
            <th scope="col" class="start">First week</th>
            <th scope="col" class="num">Accounts</th>
            {#each averages as _, i}<th scope="col" class="num"><span class="visually-hidden">Week{' '}</span>{i + 1}</th>{/each}
          </tr>
        </thead>
        <tbody>
          <tr class="all">
            <th scope="row" class="start">All</th>
            <td class="num">{formatNumber(cohorts.reduce((sum, { accounts }) => sum + accounts, 0))}</td>
            {#each averages as average}<td class="num">{average === null ? '' : percent(average)}</td>{/each}
          </tr>
          {#each cohorts as { monday, accounts, weeks } (monday)}
            <tr>
              <th scope="row" class="start">{formatDate(monday)}</th>
              <td class="num">{formatNumber(accounts)}</td>
              {#each averages as _, i}
                {const week = $derived(weeks[i + 1])}
                {#if week}
                  <td class={['num', 'cell', { open: !week.ended }]} style:background={week.ended ? shade(week.accounts / accounts) : undefined}
                    title="{week.accounts} of {plural(accounts, 'account')}, week of {formatDate(addDays(monday, 7 * (i + 1)))}{week.ended ? '' : ', which has not ended'}">
                    {percent(week.accounts / accounts)}{#if !week.ended}<span class="visually-hidden">{' '}so far</span>{/if}
                  </td>
                {:else}<td></td>{/if}
              {/each}
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
    <p class="muted note">
      Weeks go from Monday to Sunday (UTC). A dashed box is the current week, which can still grow and does not count in “All”.
      Weeks in which no account started are not listed.
    </p>
  </div>
{/if}

<style>
  .period { margin-top: 0.25rem; }
  .empty { padding: 2rem 0; }
  .grid { padding: 0; }
  table { width: auto; min-width: 100%; border-collapse: separate; border-spacing: 2px; font-size: 0.875rem; }
  th, td { padding: 0.375rem 0.5rem; border: 0; white-space: nowrap; }
  th:last-child, td:last-child { padding-right: 0.5rem; }
  .start { position: sticky; left: 0; padding-left: 1rem; background: var(--surface); }
  tbody th { font-weight: 400; color: var(--ink); }
  .all :is(th, td) { font-weight: 650; }
  .cell { min-width: 3rem; border-radius: 4px; }
  .open { outline: 1px dashed var(--axis); outline-offset: -1px; color: var(--ink-2); }
  .note { margin-top: 0.75rem; font-size: 0.875rem; max-width: 80ch; }
</style>
