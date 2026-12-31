# account-pulse

Account-centric product analytics for B2B SaaS: it shows how whole customer companies, not just individual people, use a product.

## Language

### Who is who

**Workspace**:
A SaaS product that uses account-pulse to measure its own usage. All other data belongs to exactly one Workspace.
_Avoid_: Tenant, customer, organization, project

**Member**:
A person who signs in to the dashboard and can see one or more Workspaces.
_Avoid_: User, admin

**Account**:
A company that is a customer of a Workspace.
_Avoid_: Customer, client, tenant, company

**End User**:
A person whose activity is recorded in a Workspace. An End User can act in several Accounts of the same Workspace.
_Avoid_: User, person, visitor

### Activity

**Event**:
Something one End User did, on behalf of one Account, at one moment. An action without a known End User and Account is not an Event.
_Avoid_: Action, hit, message, log

**Import**:
The deliberate loading of Events from a Workspace's past, as opposed to Events reported as they happen.
_Avoid_: Backfill, migration, sync

**Day**:
A calendar day in UTC, the same for every Workspace.

**Week**:
Seven Days from Monday to Sunday.

### Analysis

**Active**:
Said of an End User or Account with at least one Event, of any kind, in the period being considered.
_Avoid_: Engaged, live

**Feature**:
A capability of the Workspace's product, identified by the name of the Event recorded when it is used.
_Avoid_: Function, module, action

**Adopted**:
Said of a Feature an Account has used for the first time.

**Dropped**:
Said of a Feature an Account used in the previous period but not in the current one.
_Avoid_: Abandoned, churned

**Declining**:
Said of an Account whose Active End Users fell by 30% or more between the previous 28 complete Days and the latest 28, starting from at least 3.
_Avoid_: At risk, churning, inactive

**Funnel**:
An ordered series of Events to be completed within a time limit that starts at the first one. It is measured either by End User, within a single Account, or by Account, where different End Users may complete different steps.
_Avoid_: Flow, journey, conversion path

**Retention**:
The share of Accounts first Active in the same Week that are Active again in a later Week.
_Avoid_: Stickiness, return rate
