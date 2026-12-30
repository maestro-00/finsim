# ADR 0020: Optional issuer-managed card authorizations

- **Status:** Proposed
- **Date:** 2026-12-30
- **Deciders:** @mhnuk2007 under [GOVERNANCE.md](../../GOVERNANCE.md)
- **Comment period ends:** 2027-01-07 at 00:00 UTC, subject to at least seven full days from PR opening

## Context

[ADR 0004](0004-card-authorization-lifecycle.md) and [#296](https://github.com/mhnuk2007/finsim/pull/296) delivered platform-managed holds for [#204](https://github.com/mhnuk2007/finsim/issues/204). FinSim reserves funds in its own ledger and sends standard participant debit and credit legs at capture. [#422](https://github.com/mhnuk2007/finsim/issues/422) asks for the optional issuer path anticipated in ADR 0004. It lets a synthetic experiment exercise a reservation that survives an interrupted reply and must be reconciled with an independently maintained issuer.

[ADR 0001](0001-resolving-unknown-transfers.md) governs evidence-based settlement recovery. [#404](https://github.com/mhnuk2007/finsim/pull/404) protects local holds from ordinary debits and [#441](https://github.com/mhnuk2007/finsim/pull/441) persists capture ownership across participant calls. [ADR 0009](0009-optional-account-inquiry-capability.md) defines observational account inquiry. This proposal also aligns with proposed [ADR 0010](https://github.com/mhnuk2007/finsim/pull/459) for durable operation identity and [ADR 0014](https://github.com/mhnuk2007/finsim/pull/467) for independently isolated fixtures.

## Decision

### Discovery and ownership

Add `CARD_AUTHORIZATION` to the shared capability enum used by discovery and the registry. The issuer continues to support the four mandatory participant operations and the existing debit, credit, and status capabilities. For an issuer registered with the extension, require matching discovery, supported currency, active membership, and normal adapter routing checks before dispatch. On first admission, return `409 CAPABILITY_NOT_SUPPORTED` for a capability mismatch or `503 ISSUER_DISCOVERY_UNAVAILABLE` for a failed discovery call. An issuer registered without the extension uses platform-managed authorization. Direct clients and conformance tools call the extension only after successful discovery advertises it.

Enroll an issuer-managed fixture before the first financial operation on its accounts in a run. A run uses one hold owner for each issuer account and currency. An opted-in issuer with preexisting platform-owned holds on those accounts keeps the platform path for the original run and can enroll in a fresh one. Persist the owner, original run, issuer identity, and fixture association before sending the first request. Configuration changes can block dispatch while evidence is recovered from the original fixture. They cannot transfer ownership of a hold or route an old operation to a replacement fixture.

### Participant HTTP contract

Let `A` be the FinSim-generated authorization ID, `O` the immutable operation ID, and `T` the linked transfer ID. The participant binds requests to the provisioned synthetic fixture, whose identity is established by trusted routing configuration. The IDs are opaque identifiers within that context.

| Method and path under `/finsim/v1` | Body fields in addition to `operationId`, `virtualAt`, and `provenance` | Effect |
|---|---|---|
| `POST /authorizations` | `authorizationId`, `accountReference`, `money`, `expiresAt` | Place one hold, with `expiresAt > virtualAt` |
| `POST /authorizations/{A}/captures` | `transactionId`, `money`, `finalCapture` | Consume hold amount and record the source debit under `T`. Release the remainder if final or fully consumed |
| `POST /authorizations/{A}/void` | None | Release the remaining reservation and mark it `VOIDED` |
| `POST /authorizations/{A}/expire` | None | Release the remaining reservation and mark it `EXPIRED` when `virtualAt >= expiresAt` |
| `GET /authorizations/{A}` | None | Read current hold state |
| `GET /authorization-operations/{O}` | None | Read authoritative evidence for one operation, including a recorded rejection |

All four writes require an `Idempotency-Key` of 8–128 characters. Money uses the existing `Money` shape, with a decimal string of up to eight fractional digits and an explicit currency. Normalize equivalent amounts when comparing requests. All times are UTC instants. The expiry and capture requests use the original FinSim admission time on every replay. The issuer validates capture and void with `virtualAt < expiresAt` and expiry with `virtualAt >= expiresAt`. It serializes changes under the hold, so a request admitted before the deadline still cannot consume a hold that has already closed. Requests and successful reads carry `"provenance": "SYNTHETIC"`.

A create request with header `Idempotency-Key: hold-op-001`:

```json
{
  "operationId": "hold-op-001",
  "authorizationId": "auth-001",
  "accountReference": "ACC-1",
  "money": {"amount": "100.00", "currency": "USD"},
  "virtualAt": "2026-12-30T12:00:00Z",
  "expiresAt": "2026-12-30T14:00:00Z",
  "provenance": "SYNTHETIC"
}
```

A partial capture request for that hold with header `Idempotency-Key: capture-op-001`:

```json
{
  "operationId": "capture-op-001",
  "transactionId": "capture-transfer-001",
  "money": {"amount": "40.00", "currency": "USD"},
  "finalCapture": false,
  "virtualAt": "2026-12-30T12:10:00Z",
  "provenance": "SYNTHETIC"
}
```

A void or expiry request uses only the three common fields. For example, expiry at the deadline sends `{"operationId":"expiry-op-001","virtualAt":"2026-12-30T14:00:00Z","provenance":"SYNTHETIC"}` with header `Idempotency-Key: expiry-op-001`.

An applied write returns `201` with an operation receipt. The receipt contains the operation ID, authorization ID, kind (`AUTHORIZE`, `CAPTURE`, `VOID`, or `EXPIRE`), outcome (`APPLIED` or `REJECTED`), and synthetic provenance. Applied receipts include the resulting hold snapshot. Capture receipts also include the transaction ID and requested money. A rejected receipt carries the error code and message. For example, the applied capture receipt is:

```json
{
  "operationId": "capture-op-001",
  "authorizationId": "auth-001",
  "kind": "CAPTURE",
  "outcome": "APPLIED",
  "transactionId": "capture-transfer-001",
  "money": {"amount": "40.00", "currency": "USD"},
  "hold": {
    "authorizationId": "auth-001",
    "accountReference": "ACC-1",
    "currency": "USD",
    "authorizedAmount": "100.00",
    "capturedAmount": "40.00",
    "releasedAmount": "0.00",
    "remainingAmount": "60.00",
    "state": "PARTIALLY_CAPTURED",
    "expiresAt": "2026-12-30T14:00:00Z",
    "provenance": "SYNTHETIC"
  },
  "provenance": "SYNTHETIC"
}
```

`GET /authorizations/{A}` returns the current hold object in that shape. `GET /authorization-operations/{O}` returns the original receipt with `200` for either terminal outcome. A successful mutation replay returns `200` with the original receipt, even if the hold has since changed. Replays of recorded rejections return the original rejection status and body. For an unknown identity, the reads return `404 AUTHORIZATION_NOT_FOUND` or `404 AUTHORIZATION_OPERATION_NOT_FOUND`, respectively. An operation lookup miss reports only that the issuer has yet to observe a durable result.

| Write response | Meaning |
|---|---|
| `400 INVALID_REQUEST` or `MISSING_IDEMPOTENCY_KEY` | Malformed request or missing/invalid key. Structural validation precedes operation admission |
| `404 AUTHORIZATION_NOT_FOUND` | A well-formed mutation refers to a hold absent from this fixture |
| `409 IDEMPOTENCY_CONFLICT` | Either identity is already bound to a different operation or normalized request |
| `409 AUTHORIZATION_EXPIRED`, `AUTHORIZATION_ALREADY_TERMINAL`, or `AUTHORIZATION_EXPIRY_NOT_DUE` | A capture or void was admitted at or after the deadline, the hold has closed, or an expiry request is premature, respectively |
| `422 AC01`, `AC04`, `AM02`, `AM03`, `AM04`, or `OVER_CAPTURE_NOT_ALLOWED` | Unknown account, closed account, invalid amount, unsupported currency, insufficient available funds, or capture above the remaining hold, respectively |
| `422 DUPL` | A capture with a new key attempts to reuse a `(transactionId, DEBIT)` already recorded by a capture or ordinary payment |

Structural and identity errors use the existing `{"code":"…","message":"…"}` shape. After admission, the issuer records business rejections with the operation identity and returns the rejected receipt, including top-level `code` and `message`. Every admitted operation binds the key and operation ID in one fixture-scoped namespace across all four write routes and binds the authorization ID to at most one create. The receipt and the monetary mutation commit atomically. Concurrent identical requests converge on one receipt. This initial extension requires terminal receipts from issuer operations. FinSim treats a timeout or any pending or otherwise inconclusive response as `UNKNOWN`.

### Settlement and financial invariants

- The issuer serializes reservations, capture, release, and ordinary debits against the same available balance. Payment and ATM debit requests that would spend reserved funds fail with `AM04`. A hold changes reserved and available balances equally in opposite directions. The issuer maintains `available + reserved = settled` and `authorized = captured + released + remaining`, with non-negative reservation components. Capture is limited to the remainder. Void and expiry release that remainder. A final partial capture releases the difference and closes the hold.
- Issuer capture consumes the reservation and records the debit atomically. Uniqueness of `(transactionId, DEBIT)` spans the capture and standard payment write routes. A new write that collides with an existing debit returns the standard `422 DUPL` in either direction. The payment route returns its existing error body and the capture route records a rejected operation receipt. The original debit and hold balances are unaffected by the collision. Identical retries still use the original operation's replay rules.
- A capture debit is visible as `COMPLETED` under `GET /finsim/v1/payments/{T}?leg=DEBIT` and eligible for the standard reversal credit with `reversalOf: T`. FinSim requires the matching applied capture receipt before crediting the merchant. A completed debit under `T` alone could belong to an ordinary payment whose identity collided with the capture. The linked transfer supplies the original end-to-end reference for the merchant credit.
- On confirmed merchant rejection, FinSim reverses the source debit using ADR 0001's separate reversal identity and original debit reference. A reversal restores the debit amount to settled and available funds without restoring the consumed hold or released remainder. The hold snapshot reports gross captured amount and state, including `CAPTURED` for a closed hold. The linked settlement separately reports the final transfer outcome and reversal evidence. Until reversal is confirmed, the transfer remains `UNKNOWN` with `REVERSE_DEBIT` pending. Definitive rejection of the reversal keeps it `UNKNOWN` and sets `needsManualReview`.
- The FinSim ledger has no local reservation for issuer-managed holds. It posts one balanced journal keyed to the linked transfer when both settlement legs are confirmed, in the same transaction as local finalization. The issuer-managed path owns this posting and suppresses the generic transfer and local `HOLD_CAPTURE` posting paths for that transfer. A confirmed reversal has zero net settlement effect and no settlement journal for the attempt. Persist immutable debit, rejection, and reversal evidence. History and traces expose unresolved settlement and the possible lag of the FinSim projection. Optional `ACCOUNT_INQUIRY` may compare participant and projected balances for diagnosis. Only operation or leg evidence can establish an outcome.

### Recovery, virtual time, and fixture lifecycle

Persist identity and the normalized request before HTTP dispatch. Follow [V15 capture ownership](../architecture/capture-pool.md) with a durable claim, short database transactions, and participant calls outside transactions. Serialize competing mutations on the same hold. While a prior operation or capture settlement is unresolved, a different mutation receives `409 RECONCILIATION_REQUIRED`; a due expiry is recorded for processing after recovery. Recheck the claim, original run, and fixture association before finalization. The recovery worker resumes the original operation with its original identities after restart and verified shutdown of any predecessor. An elapsed timeout or an advanced clock grants no takeover.

Extend the FinSim-facing API for issuer-managed holds with `GET /api/v1/authorization-operations/{O}` and `POST /api/v1/authorization-operations/{O}/resolve`. Authorize and void return `202` with the authorization and operation IDs, outcome `UNKNOWN`, and synthetic provenance if dispatch leaves the outcome inconclusive. Return the same initial receipt on identical client replay. The operation read returns current evidence (`PENDING`, `UNKNOWN`, `APPLIED`, or `REJECTED`) and any pending action or reason. Resolve is idempotent and returns the current receipt, including `UNKNOWN` if the outcome remains inconclusive. Scheduled expiry creates the same durable operation receipt, discoverable through the issuer-managed authorization read. Capture continues to use the linked transfer ID and transfer resolve route. The platform-managed API retains its existing behavior.

| Evidence during resolve | Action |
|---|---|
| Issuer receipt shows applied or rejected | Finalize the original hold operation from that receipt. For applied capture, recover the linked settlement from leg status |
| Merchant credit is confirmed | Finalize the original transfer and post its journal once |
| Merchant credit is definitively rejected after the debit | Query or execute the original reversal under its stable identity |
| Operation or leg is absent on an authoritative lookup | Redispatch only under the original binding when the participant contract guarantees durable, atomic deduplication against a late original delivery. Otherwise retain `UNKNOWN` |
| Lookup fails, evidence conflicts, or the result is pending | Retain `UNKNOWN` and keep the competing mutation fenced |

Keep identity bindings and terminal receipts for the fixture's recovery lifetime. A crash after external application or after a terminal leg result can then finish from authoritative evidence with the same identities. Rejected or compensated capture attempts require a new key for a new business attempt and remain subject to the issuer's current remaining hold.

Use FinSim virtual time for admission and expiry. Use wall time for HTTP deadlines and audit timestamps. Before a capture or void at or past the deadline, record or reuse the due expiry operation and block that new mutation. Schedule expiry after commit, enqueue it from the clock callback, and dispatch outside both clock and database locks. A clock advance can make release due before an issuer confirms it. Report expiry as pending or `UNKNOWN` until authoritative evidence arrives. A callback must match the original run and fixture, and a pending capture resolves before the expiry releases any remainder.

Block snapshot, reset, and restore while an issuer-managed fixture is attached, including while it is idle or draining. Serialize attach, detach, and lifecycle operations under the simulation control guard. Allow detachment only after external holds and in-flight effects have been resolved, late requests have been fenced at the participant, and recovery evidence is retained. A restart reuses the original run and fixture. Replay uses a fresh isolated fixture. Platform-only runs keep the lifecycle defined by [ADR 0005](0005-simulation-snapshot-reset-restore.md).

## Alternatives considered

| Option | Reason to reject it |
|---|---|
| Mirror the reservation as a second FinSim hold | It reserves the same funds twice and creates conflicting balance authorities |
| Fall back to a platform hold after issuer timeout | The issuer may already have reserved funds for the original operation |
| Send a standard source debit after issuer capture | The capture already debited the source |
| Reverse an ambiguous credit or infer it from balance inquiry | The merchant may already have been credited, and a balance read cannot identify the operation |
| Reset, restore, or expire the issuer by changing only local state | Independent issuer effects can survive the local change |

## Consequences

Legacy participants keep the four mandatory operations. Opted-in issuers take on durable receipts, atomic hold/debit behavior, and fixture isolation. FinSim gains an explicit way to observe unresolved issuer state, with potentially longer-lived `UNKNOWN` outcomes when evidence or participant access is missing.

This design preserves the [locked rules](../roadmap.md#7-locked-rules) for adapter-only access, declared capabilities, idempotency, resolution before retry, balanced journals, append-only finality, conservation, deterministic virtual time, and synthetic data. It applies only to synthetic fixtures. Cockpit authorization visualization is tracked in [#213](https://github.com/mhnuk2007/finsim/issues/213).

After approval, file implementation issues for the contract and registry, orchestration and recovery, lifecycle fencing, and participant conformance tooling. Pair the OpenAPI change with the API catalogue. Allocate the next globally sequential Flyway version at implementation time, currently **V18+** after [V17](../../finsim-api/src/main/resources/db/migration/V17__fault_rule_registration_order.sql). Use an additive migration and verify both a clean install and an upgrade from the populated predecessor, including existing bank and ATM registrations.

## Verification

Use a seeded issuer and merchant in separate stores and inspect both stores independently of the FinSim ledger. Direct participant conformance covers discovery, receipts, hold effects, and source debit/reversal behavior. End-to-end scenarios exercise orchestrated effects and journals. The amounts below are USD, with a fresh fixture per case except where a sequence is shown. Ledger counts refer to issuer-managed settlement journals created by the case.

| Case | Expected outcome | Issuer reservation | Settled participant deltas and FinSim journals |
|---|---|---|---|
| Legacy participant omits the capability | Mandatory checks pass, issuer extension checks skip, platform hold path succeeds | No issuer reservation | Existing platform capture produces one debit, one credit, and one `HOLD_CAPTURE` journal |
| Opted-in issuer fails discovery, disagrees with registration, or advertises a broken route | Routing fails before write on failed or mismatched discovery. Broken routes fail conformance, and an inconclusive dispatched write remains `UNKNOWN` | Zero for routing failures. A broken write reply requires operation evidence before asserting a balance | No merchant credit or settlement journal before confirmation |
| Authorize 100, attempt ordinary payment and ATM debits above available funds | Hold applied, both debits rejected with `AM04` | 100 | No settled movement or journals |
| Capture 40, then capture the remaining 60 | `PARTIALLY_CAPTURED`, then `CAPTURED`; both settlements complete | 60, then 0 | Issuer −100, merchant +100, two journals |
| Final capture of 40 on a 100 hold | Hold `CAPTURED`, settlement completes, and 60 is released | 0 | Issuer −40, merchant +40, one journal |
| After settling 40, void or expire the rest | Hold `VOIDED` or `EXPIRED`; later capture rejected | 0 | Earlier −40/+40 and one journal remain |
| Replay a mutation, conflict on key or operation ID, or race capture against void | Identical replay returns original receipt. Conflicts fail. With a full capture racing void, exactly one closes the hold | 0 after the winning mutation | One debit, credit, and journal if capture wins; otherwise zero |
| On a 100 hold, apply an ordinary issuer debit of 20 directly, then attempt a capture of 40 using the same transaction ID and a fresh key | Capture returns `422 DUPL`; its operation lookup returns the recorded rejection, and debit status still identifies the original leg | 100; capture consumes zero | Issuer −20 once, merchant zero, no FinSim settlement journal |
| Capture and settle 40 on a 100 hold, then submit an ordinary issuer debit using the capture transaction ID and a fresh key | Payment route returns `422 DUPL`; the original capture receipt and debit status still identify the applied capture | 60; duplicate consumes zero | Issuer −40 and merchant +40 once, one FinSim settlement journal |
| Reject insufficient funds, wrong currency, over-capture, or early expiry | Return and preserve the relevant rejection. Status lookup returns recorded evidence | Unchanged | Zero settled movement and journals |
| Drop the request and separately drop the reply for authorize, void, and expiry | Initially `UNKNOWN`, then resolve the original operation using lookup and safe same-identity replay | One 100 hold after authorize, or one release to 0 after void or expiry | Zero settled movement and journals for these operations |
| Drop the request and separately drop the reply for issuer capture and merchant credit | `UNKNOWN` until resolved; retry or find the original leg, then complete | 60 after a single capture of 40 | Exactly −40/+40 and one journal, including concurrent resolve |
| Reject merchant credit and drop the request or reply for the reversal | `UNKNOWN` until the original reversal is confirmed, then transfer rejected | 60 after a non-final capture of 40. A final capture stays closed | One debit and one compensating credit at issuer, net zero; merchant zero and no settlement journal |
| Reject reversal or return only ambiguous status and a matching account balance | `UNKNOWN`; rejected reversal flagged for manual review | 60 after issuer captures 40 | No new movement from inquiry and no settlement journal |
| Deliver the original command late, race expiry with capture, or restart after external apply and before local commit | Original identities retain ownership. A due expiry waits for unresolved capture. Late completion and restart neither reopen nor duplicate the hold | At most the original reservation, with any due remainder released once after recovery | At most one debit, one credit, and one journal per completed capture |
| Request snapshot, reset, or restore with an attached fixture, then try delayed old work against a fresh fixture | Lifecycle operation refused while attached. Old work is fenced after verified detachment | Old reservation preserved until resolved; fresh fixture unaffected | No old-run mutation or journal in the new fixture |

Add capability-gated HTTP checks to the [participant conformance suite](../../contract/conformance/README.md) and `finsim verify`. A successful discovery that omits the capability skips extension checks. An advertised extension must pass. Add a PostgreSQL-backed scenario or property test that permutes duplicate requests, reply loss, late delivery, restart, and concurrent resolution. Assert the reservation equations, one effect per operation ID, a zero net effect after confirmed compensation, and one balanced journal per fully settled capture. Run existing platform authorization and hold-protection tests as regressions.
