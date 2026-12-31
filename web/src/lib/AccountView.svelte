<script lang="ts">
  import { api, type Feature } from './api'
  import Change from './Change.svelte'
  import DailyChart from './DailyChart.svelte'
  import { formatDate, formatNumber } from './format'
  import { route } from './router.svelte'
  import Stat from './Stat.svelte'
  import Status from './Status.svelte'

  const id = $derived(route.param('id'))
  const groups: { status: Feature['status']; title: string; note: string }[] = [
    { status: 'dropped', title: 'Dropped', note: 'Used in the previous 28 days, not in the latest' },
    { status: 'adopted', title: 'Adopted', note: 'Used for the first time in the latest 28 days' },
    { status: 'used', title: 'In use', note: 'Used in the latest 28 days, and before' },
    { status: 'unused', title: 'Not used', note: 'No use in the last 56 days' },
  ]
</script>

<a class="back" href={route.list}>Back to accounts</a>
{#await api.account(id)}
  <Status />
{:then { account, days, features, users, periods, firstActiveAt }}
  {const total = $derived((from: string, to: string) => days.reduce((sum, d) => (d.day >= from && d.day <= to ? sum + d.events : sum), 0))}
  {const events = $derived(total(periods.currentFrom, periods.currentTo))}
  {const eventsBefore = $derived(total(periods.previousFrom, periods.previousTo))}
  <h1>{account.name}</h1>
  <p class="muted">Latest 28 days, compared with the 28 before</p>
  <dl class="panel stats">
    <Stat label="Active end users" value={formatNumber(account.activeUsers)}>
      <Change now={account.activeUsers} before={account.previousActiveUsers} /> from {formatNumber(account.previousActiveUsers)}{account.declining ? '. Declining' : ''}
    </Stat>
    <Stat label="Events" value={formatNumber(events)}>
      <Change now={events} before={eventsBefore} /> from {formatNumber(eventsBefore)}
    </Stat>
    <Stat label="Last active" value={formatDate(account.lastActiveAt)}>First active {formatDate(firstActiveAt)}</Stat>
  </dl>

  <div class="charts">
    <div class="panel"><DailyChart title="Active end users per day" {days} measure="activeUsers" unit="active end user" split={periods.currentFrom} /></div>
    <div class="panel"><DailyChart title="Events per day" {days} measure="events" unit="event" split={periods.currentFrom} /></div>
  </div>

  <div class="tables">
    <section class="panel">
      <h2>Features</h2>
      <div class="scroll">
        <table>
          <thead><tr><th>Feature</th><th class="num">Events before</th><th class="num">Events now</th><th class="num">Change</th></tr></thead>
          {#each groups as group}
            {const rows = $derived(features.filter((f) => f.status === group.status))}
            {#if rows.length}
              <tbody>
                <tr class="group"><th colspan="4" scope="rowgroup"><strong>{group.title}</strong> {group.note}</th></tr>
                {#each rows as feature}
                  <tr>
                    <td>{feature.name}</td>
                    <td class="num">{formatNumber(feature.previousEvents)}</td>
                    <td class="num">{formatNumber(feature.events)}</td>
                    <td class="num"><Change now={feature.events} before={feature.previousEvents} /></td>
                  </tr>
                {/each}
              </tbody>
            {/if}
          {/each}
        </table>
      </div>
    </section>
    <section class="panel">
      <h2>End users</h2>
      <div class="scroll">
        <table>
          <thead><tr><th>ID</th><th class="num">Events now</th><th class="right">Last active</th></tr></thead>
          <tbody>
            {#each users as user}
              <tr class={{ muted: user.events === 0 }}>
                <td>{user.id}</td><td class="num">{formatNumber(user.events)}</td><td class="right">{formatDate(user.lastActiveDay)}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
      {#if users.length === 100}<p class="muted">Showing the 100 most active.</p>{/if}
    </section>
  </div>
{:catch error}
  <Status {error} />
{/await}

<style>
  .back { display: inline-block; color: var(--ink-2); font-size: 0.9375rem; margin-bottom: 0.75rem; }
  .stats { margin: 1.25rem 0 1rem; }
  .charts, .tables { display: grid; gap: 1rem; grid-template-columns: repeat(auto-fit, minmax(min(100%, 26rem), 1fr)); margin-bottom: 1rem; align-items: start; }
  .tables h2 { margin-bottom: 0.5rem; }
  .group th { padding-top: 1.25rem; font-weight: 400; }
  .group strong { color: var(--ink); font-size: 1rem; margin-right: 0.35rem; }
  td { white-space: nowrap; }
</style>
