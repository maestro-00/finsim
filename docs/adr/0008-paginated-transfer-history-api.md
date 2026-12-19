# ADR 0008: Paginated transfer history API

- **Status:** Accepted
- **Date:** 2026-12-10
- **Deciders:** @mhnuk2007
- **Comment period ends:** 2026-12-18

## Context

FinSim can create and retrieve individual transfers but cannot list them. The Cockpit therefore relies on browser-local history in Live mode, which omits transfers created by other clients and does not follow the user across browsers or devices. Transfer responses also lack network and persistence timestamps needed to filter and order history. See [issue #170](https://github.com/mhnuk2007/finsim/issues/170).

This decision covers the Platform / Network API (`/api/v1/*`) documented in [the OpenAPI contract](../../contract/finsim-v1.openapi.yaml). Contract changes require an ADR under [CONTRIBUTING.md](../../CONTRIBUTING.md) and [GOVERNANCE.md](../../GOVERNANCE.md). External participant APIs (`/finsim/v1/*`) keep their existing contract.

[ADR 0005](0005-simulation-snapshot-reset-restore.md) scopes transfers to simulation runs. A reset or restore starts a fresh run and preserves records from previous runs for historical queries.

## Decision

- Add `GET /api/v1/transfers` with optional `networkId`, `state`, and `institutionId` filters. `institutionId` matches either endpoint institution. Blank filter values are treated as unset.
- Scope the list to the active run by default using `SimulationRunContext.resolveRunId`. Accept an explicit `simulationRunId` to query historical runs. As in [ADR 0006](0006-ledger-read-api.md), the run ID must be nonblank and at most 64 characters when supplied.
- Return a `TransferPage` object containing `items`, `total`, `limit`, and `offset`. Items use `TransferSummary`: the transfer response fields plus `networkId`, `createdAt`, and `updatedAt`, without `stageHistory`.
- Default `limit` to 25 and `offset` to 0. Accept integer limits from 1 through 100 and nonnegative integer offsets. Invalid filter or pagination values, including argument type mismatches, return `400 INVALID_REQUEST`.
- Order results by `createdAt DESC, id DESC` for deterministic pagination. List queries return summaries directly and do not load transfer stages.
- Add the same network and timestamp fields to the existing `Transfer` response schema. Update the OpenAPI contract and move transfer history into the implemented section of the [API catalogue](../api-catalogue.md).
- Add Flyway indexes for `(simulation_run_id, created_at DESC, id DESC)` and `(simulation_run_id, network_id, state, created_at DESC, id DESC)` in the next available migration, V12 or later.
- List transfers for the selected network in the Cockpit using the Platform API in Live mode and the Demo engine in Demo mode. Preserve manual transaction ID lookup and deep links through [the Cockpit URL state](../../web/src/lib/urlState.ts). CLI listing is a follow-up.

## Alternatives considered

| Option | Why not |
|---|---|
| Return a bare array | Transfer history grows without bound and needs pagination metadata. |
| Include stage history in each list item | Requires stage retrieval for every row and can cause N+1 queries; details remain available from the individual transfer endpoint. |
| Keep Live history only in browser storage | Does not show transfers created by other clients and is not shared across browsers/devices. |
| List transfers across all runs by default | Transfers from previous runs would appear in current Cockpit history after a reset or restore. |
| Add a CLI command in the same change | The maintainer recommends keeping the API and Cockpit change focused; CLI can follow separately. |

## Consequences

- Cockpit and other clients can page through shared transfer history and sort/filter it consistently.
- The Platform API gains an endpoint and additive fields on the transfer response.
- Database indexes add storage and write-maintenance cost in exchange for efficient ordered listing.
- This decision does not change transfer state transitions, financial effects, or locked rules.

## Verification

- API tests cover active and historical run isolation across reset, filters, blank filters, pagination defaults and bounds, invalid values including type mismatches, totals, stable ordering, and omission of stage history.
- Verify list queries avoid per-transfer stage reads; run migration, database, and module-boundary tests.
- Cockpit tests cover Live and Demo listing, selected network filtering, pagination, manual transaction lookup, and deep links.
- Run `./gradlew spotlessCheck`, `./gradlew test`, OpenAPI Spectral lint, and `npm run typecheck`, `npm run test`, and `npm run build` in `web/`.
