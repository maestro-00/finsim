# ADR 0008: Paginated transfer history API

- **Status:** Proposed
- **Date:** 2026-12-10
- **Deciders:** @mhnuk2007
- **Comment period ends:** 2026-12-17 (or later, based on the date this ADR is opened for review)

## Context

FinSim can create and retrieve individual transfers but cannot list them. The Cockpit therefore relies on browser-local history in Live mode, which omits transfers created by other clients and does not follow the user across browsers or devices. Transfer responses also lack network and persistence timestamps needed to filter and order history. See [issue #170](https://github.com/mhnuk2007/finsim/issues/170).

The `finsim/v1` contract is governed independently and contract changes require an ADR under [CONTRIBUTING.md](../../CONTRIBUTING.md) and [GOVERNANCE.md](../../GOVERNANCE.md). ADR 0002 is already accepted for the ATM participant and partial-dispense decision, so this decision uses the next available ADR number.

## Decision

Subject to approval after the governance comment period:

- Add `GET /api/v1/transfers` with optional `networkId`, `state`, and `institutionId` filters. `institutionId` matches either endpoint institution. Blank filter values are treated as unset.
- Return a `TransferPage` object containing `items`, `total`, `limit`, and `offset`. Items use `TransferSummary`: the transfer response fields plus `networkId`, `createdAt`, and `updatedAt`, without `stageHistory`.
- Default `limit` to 25 and `offset` to 0. Accept limits from 1 through 100 and offsets greater than or equal to 0. Invalid filter or pagination values return `400 INVALID_REQUEST`.
- Order results by `createdAt DESC, id DESC` for deterministic pagination. List queries return summaries directly and do not load transfer stages.
- Add the same network and timestamp fields to the existing `Transfer` response schema and document the endpoint and errors in the OpenAPI contract.
- Add Flyway indexes for `(created_at DESC, id DESC)` and `(network_id, state, created_at DESC, id DESC)`.
- Use the endpoint in the Cockpit's Live and Demo modes, with listing filtered by the selected network. Keep the existing transaction ID lookup. Do not add a CLI listing command in this change.

## Alternatives considered

| Option | Why not |
|---|---|
| Return a bare array | Transfer history grows without bound and needs pagination metadata. |
| Include stage history in each list item | Requires stage retrieval for every row and can cause N+1 queries; details remain available from the individual transfer endpoint. |
| Keep Live history only in browser storage | Does not show transfers created by other clients and is not shared across browsers/devices. |
| Add a CLI command in the same change | The maintainer recommends keeping the API and Cockpit change focused; CLI can follow separately. |

## Consequences

- Cockpit and other clients can page through shared transfer history and sort/filter it consistently.
- The `finsim/v1` response contract gains fields and an endpoint; clients must tolerate the new fields, and the contract change must be recorded in the project changelog as required before 1.0.
- Database indexes add storage and write-maintenance cost in exchange for efficient ordered listing.
- This decision does not change transfer state transitions, financial effects, or locked rules.

## Verification

- API tests cover filters, blank filters, pagination defaults/bounds, invalid values including type mismatches, totals, stable ordering, and omission of stage history.
- Verify list queries avoid per-transfer stage reads; run migration, database, and module-boundary tests.
- Cockpit tests cover Live and Demo listing, selected-network filtering, pagination parameters, and manual transaction lookup.
- Run `./gradlew spotlessCheck`, `./gradlew test`, OpenAPI Spectral lint, and `npm run typecheck`, `npm run test`, and `npm run build` in `web/`.
