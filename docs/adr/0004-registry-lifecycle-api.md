# ADR 0004: Registry lifecycle API

- **Status:** Proposed
- **Date:** 2026-12-07
- **Deciders:** @mhnuk2007
- **Comment period ends:** 2026-12-14

## Context

The registry stores institution status and network membership, but those lifecycle operations
are not available through the Platform API. Issue #194 adds them for routing and network
administration. Registry writes are unauthenticated, so new and existing registry mutations must
respect the production administration guard convention from #177.

## Decision

- Expose status changes through `PATCH /api/v1/institutions/{id}` with status `ACTIVE` or
  `SUSPENDED`.
- Expose member removal through
  `DELETE /api/v1/networks/{networkId}/members/{institutionId}`. Removal detaches membership
  without deleting the institution or changing transfer history.
- Keep suspension enforcement in the existing `Registry.requireRoutable(...)` check.
- Return `403 ADMIN_DISABLED` for registry writes when
  `finsim.platform.admin-enabled` is false; default true locally and false in `prod`.

## Alternatives considered

| Option | Why not |
|---|---|
| Delete the institution when removing it from a network | Membership and institution lifecycle are separate; institutions may participate in other networks. |
| Add status changes to the participant API | Registry administration belongs to the Platform API; participants do not own FinSim registry state. |

## Consequences

- Operators can suspend routing or detach members through the API and CLI.
- Production deployments must explicitly enable registry administration to use these writes.
- Existing transfers and institution records remain intact when membership is removed.

## Verification

Cover transitions, routing behavior, not-found cases, mutation guard behavior, OpenAPI responses,
and CLI requests in registry service, API, and CLI tests.
