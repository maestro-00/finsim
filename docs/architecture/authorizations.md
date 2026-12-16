# Card authorization architecture

[ADR 0004](../adr/0004-card-authorization-lifecycle.md) defines the card authorization lifecycle. The platform manages synthetic holds in its own ledger. Participants use their existing debit and credit endpoints during capture. Issuer-managed hold routing under the optional `CARD_AUTHORIZATION` capability is follow-up work from ADR 0004.

## Balances and lifecycle

An authorization increases the cardholder's reserved balance and reduces available balance by the same amount. Settled balance stays unchanged. A capture settles the captured amount and consumes that portion of the reservation. A final capture also releases any uncaptured remainder. Void and expiry release the remainder and preserve earlier settlements.

Each mutation requires an idempotency key. Replaying a completed request returns its original response and GET returns current state. A capture response includes the resulting transfer ID and state. A replacement capture after rejection uses a new key. A refund uses a sibling transfer with the captured transfer ID as its reference.

## Capture and recovery

FinSim commits the capture attempt and stable transfer identity before sending legs. A per-attempt lock serializes execution with transfer resolution. A completed capture commits the transfer, a balanced `HOLD_CAPTURE` journal entry, the outcome, and the authorization update in one transaction. Pending or rejected payment legs emit no ordinary transfer journal entries. Participant recovery still reverses a confirmed debit when the destination rejects its credit.

For an `UNKNOWN` capture, use `POST /api/v1/transfers/{transactionId}/resolve`. While it is unsettled, the hold remains reserved and competing captures and voids receive `409 RECONCILIATION_REQUIRED`. Once the result is definitive, FinSim settles a confirmed capture and expires any due remainder. Participant leg keys stay stable when FinSim retries after a local failure.

## Virtual time and simulation runs

Authorization expiry uses virtual time. Database audit timestamps use wall time. FinSim reads virtual time before opening authorization transactions and schedules timers after commit. Clock callbacks check the run, the deadline, and the hold state. Capture and void also enforce expiry on access.

Snapshots include open authorizations and their completed capture links. Restore creates the holds in the new run using the reservations already restored by the ledger, and schedules fresh callbacks against that run. Reset starts with no active authorizations. Snapshot creation returns `409 RECONCILIATION_REQUIRED` while a capture is unsettled.
