# Quickstart

> **Status: runnable platform baseline (milestone 1 in final release readiness, plus M2 ATM participant & virtual-clock foundations).**
> The database, FinSim platform API, institution registry, payment transfer orchestration (`POST /api/v1/networks/{networkId}/transfers`), ATM withdrawal orchestration (`POST /api/v1/networks/{networkId}/atm/withdrawals`), reconciliation resolution (`POST /api/v1/transfers/{id}/resolve`), trace recording (`GET /api/v1/transfers/{id}/trace`), fault injection (`POST/GET/DELETE /api/v1/faults`), property-based chaos testing (#24), CLI commands, Web Simulation Cockpit (`web/`), four sample banks (Java, Python, Node.js, Go), and the Java sample ATM (`atm-01`) are **runnable today**.
> Track detailed issue progress in [milestone-1-issues.md](milestone-1-issues.md) and [good-first-issues.md](good-first-issues.md).

---

## Prerequisites

- **Docker and Docker Compose** (for PostgreSQL)
- **Java 21+** (for building FinSim and Java sample bank from source)
- **Node.js 20+** (optional, for running the Node sample bank or `web/` Simulation Cockpit)
- **Python 3.11+** (optional, for running the Python sample bank)
- **Go 1.22+** (optional, for running the Go sample bank)
- **Git**

---

## 1. Start the System

You can run FinSim either as a full containerized multi-service stack using Docker Compose, or locally via Gradle.

### Option A: Full Multi-Container Stack (Recommended — Zero Local Setup)

To bring up the entire platform — PostgreSQL 17, FinSim API, Bank A, Bank B, and Sample ATM (`atm-01`) — with a single command:

```bash
docker compose up -d
```

This orchestrates:
- **`postgres`** (PostgreSQL 17, host port `5433`, internal port `5432`)
- **`bank-a`** (Sample Bank A in Java, port `9001`)
- **`bank-b`** (Sample Bank B in Java, port `9002`)
- **`atm-01`** (Sample ATM terminal in Java, port `9005`)
- **`finsim-api`** (FinSim Platform API, port `8080`, with database and seed endpoints configured)

Verify the stack health:
```bash
docker compose ps
# Verify individual services:
curl http://localhost:8080/actuator/health
curl http://localhost:9001/finsim/v1/institution/health
curl http://localhost:9002/finsim/v1/institution/health
curl http://localhost:9005/finsim/v1/institution/health
```

Optional sample-bank and Cockpit services are available through profiles. Each bank remains independent of the default Java bank routing:

```bash
docker compose --profile bank-python up -d bank-python  # port 9003
docker compose --profile bank-go up -d bank-go          # port 9004
docker compose --profile bank-node up -d bank-node      # port 9012
docker compose --profile web up -d finsim-web           # http://localhost:3000
```

Each sample participant exposes `/finsim/v1/institution/health`. Register an optional bank with the API and join it to `sandbox` manually when needed. The default stack seeds and routes through Java `bank-a`, `bank-b`, and `atm-01`.

### Option B: Local Gradle Development (Database in Docker)

If developing locally:

```bash
# 1. Start PostgreSQL 17 container on port 5433
docker compose up -d postgres

# 2. Start the FinSim API (runs on http://localhost:8080)
./gradlew :finsim-api:bootRun
```

### Option C: Using Testcontainers (No pre-existing DB needed)

```bash
# Starts FinSim API attached to an ephemeral Testcontainers PostgreSQL 17 container
./gradlew :finsim-api:bootTestRun
```

Verify that FinSim is healthy:

```bash
curl http://localhost:8080/actuator/health
# {"status":"UP"}
```

On startup, Flyway automatically runs database migrations (`V1__baseline.sql`, `V2__registry.sql`, `V3__widen_transfer_amount_scale.sql`, `V4__add_fault_rule_seed.sql`, `V5__add_transfer_trace_events.sql`, `V6__add_fault_rule_stage_and_behavior.sql`, `V7__add_trace_virtual_at.sql`, `V8__add_atm_withdrawals_and_registry_expansion.sql`), creates the `sandbox` network (USD), and seeds member institutions (`bank-a`, `bank-b`, plus `atm-01` under the `docker` profile).

---

## 2. Start the Sample Participants

FinSim includes independent in-memory sample banks implementing the `finsim/v1` participant contract in Java (`samples/bank-java`), Python (`samples/bank-python`), Node.js/TypeScript (`samples/bank-node`), and Go (`samples/bank-go`), plus an independent Java ATM terminal (`samples/atm-java`).

### Option A: Java Sample Banks (Bank A & Bank B)

In a new terminal, start **Bank A** on port 9001:

```bash
./gradlew :sample-bank-java:bootRun
```

In another terminal, start **Bank B** on port 9002:

```bash
./gradlew :sample-bank-java:bootRun --args="--spring.profiles.active=bank-b"
```

### Option B: Python (FastAPI) Sample Bank

FinSim also provides a standalone Python participant bank on port 9003:

```bash
cd samples/bank-python
python3 -m venv .venv
source .venv/bin/activate  # On Windows: .venv\Scripts\activate
pip install -r requirements.txt
python app.py              # starts on port 9003
```

### Option C: Node.js / TypeScript Sample Bank

FinSim also provides a standalone Node.js / TypeScript participant bank on port 9012:

```bash
cd samples/bank-node
npm ci
npm run build              # optional: npm start runs this automatically
npm start                  # starts on port 9012
```

On PowerShell, use `$env:PORT=9010; npm start` to override the port.

### Option D: Go Sample Bank

FinSim also provides a standalone Go participant bank on port 9004 using only the Go standard library (`net/http`):

```bash
cd samples/bank-go
go run .                   # starts on port 9004 (or PORT=9010 go run .)
```

### Option E: Java Sample ATM (`atm-01`)

FinSim also provides a standalone synthetic ATM participant (`samples/atm-java`, implementing `/finsim/v1/atm/*`, cassette note inventories, and hardware fault simulation per [ADR 0002](adr/0002-atm-participant-and-partial-dispense.md)) on port 9005:

```bash
./gradlew :sample-atm-java:bootRun
```

### Verify Participant Endpoints

Verify their participant contract endpoints:

```bash
# Health & versioning
curl http://localhost:9001/finsim/v1/institution/health
curl http://localhost:9002/finsim/v1/institution/health
curl http://localhost:9003/finsim/v1/institution/health
curl http://localhost:9012/finsim/v1/institution/health
curl http://localhost:9004/finsim/v1/institution/health
curl http://localhost:9005/finsim/v1/institution/health

# Capabilities
curl http://localhost:9001/finsim/v1/institution/capabilities
curl http://localhost:9003/finsim/v1/institution/capabilities
curl http://localhost:9012/finsim/v1/institution/capabilities
curl http://localhost:9004/finsim/v1/institution/capabilities
curl http://localhost:9005/finsim/v1/institution/capabilities

# Inspect initial synthetic balances & ATM cassettes
curl http://localhost:9001/sample/accounts
curl http://localhost:9002/sample/accounts
curl http://localhost:9005/sample/cassettes
```

You can even test a direct idempotent payment leg against Bank A:

```bash
curl -i -X POST http://localhost:9001/finsim/v1/payments \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-key-0001" \
  -d '{"transactionId":"tx-demo-1","direction":"DEBIT","accountReference":"ACC-1","money":{"amount":"100.00","currency":"USD"},"reference":"DEMO-001","provenance":"SYNTHETIC"}'
```

---

## 3. Interact with the Registry via the CLI

FinSim includes a CLI to manage institutions and networks. Build the CLI distribution:

```bash
./gradlew :finsim-cli:installDist
```

On Linux/macOS:
```bash
alias finsim="$(pwd)/finsim-cli/build/install/finsim/bin/finsim"
```

On Windows (PowerShell):
```powershell
Set-Alias finsim "$PWD\finsim-cli\build\install\finsim\bin\finsim.bat"
```

*(Alternatively, run commands directly via `./gradlew :finsim-cli:run --args="<command>"`)*

### List Seeded Institutions and Networks

```bash
# View institutions registered in the system
finsim institutions

# View details for a single institution
finsim institutions --id bank-a

# View the seeded sandbox network and its members
finsim networks --id sandbox

# Discover participant directory and routing capabilities
finsim directory --network sandbox
```

### Register and Join a Custom Institution

```bash
# Register a custom merchant service
finsim register --id merchant-x --name "Merchant X" --base-url http://localhost:9100 \
  --capabilities ACCOUNT_CREDIT

# Join it to the sandbox network
finsim join --network sandbox --institution merchant-x

# Verify updated network membership
finsim networks --id sandbox
```

### Validate Participant Compliance

FinSim includes a conformance test engine that checks participant banks against the contract suite, including edge-case probes:

```bash
finsim verify --url http://localhost:9001
```

---

## 4. Transfer Execution & Fault Injection

FinSim allows operators and developers to execute payments, inspect append-only execution traces, inject deterministic faults, and reconcile uncertain outcomes directly from the CLI.

### Transfer Orchestration

Initiate a transfer across institutions in the sandbox network:

```bash
finsim transfer \
  --network sandbox \
  --from bank-a:ACC-1 --to bank-b:ACC-2 \
  --amount 100.00 --currency USD \
  --reference DEMO-001
```

*(Tip: Accounts can be specified using compound notation `--from bank-a:ACC-1` or flags `--from bank-a --from-account ACC-1`. Pass `--idempotency-key <key>` or let FinSim automatically generate a unique UUID. Append `--json` or `-j` for raw machine-readable JSON output.)*

FinSim coordinates the workflow:
1. Validates institution capabilities and network membership.
2. Executes `DEBIT` on Bank A (`http://localhost:9001/finsim/v1/payments`) with a deterministically derived stage idempotency key.
3. Executes `CREDIT` on Bank B (`http://localhost:9002/finsim/v1/payments`).
4. Moves the aggregate state from `CREATED` to `COMPLETED`.

### Inspecting Append-Only Execution Traces

Inspect the full lifecycle trace of the payment:

```bash
finsim trace <transactionId>
```

The trace captures:
- Aggregate stage transitions (`CREATED` → `ACCEPTED` → `IN_PROGRESS` → `COMPLETED`).
- Outbound HTTP participant requests, response status codes, and call durations.
- Injected faults and rule evaluations.

### Injecting Faults and Handling `UNKNOWN`

In payment networks, network timeouts and uncertain delivery cannot simply be marked "failed" — money may have already left the source account. FinSim makes this failure mode reproducible:

```bash
# 1. Simulate a network timeout on Bank B for 1 call
finsim fault add --target bank-b --type TIMEOUT --times 1

# (Other fault types include DELAY with --delay <ms> and DUPLICATE_DELIVERY, with optional --probability, --seed, --stage, and --behavior)

# 2. Verify registered fault rules
finsim fault list

# 3. Attempt a transfer: ends in UNKNOWN (never falsely marked FAILED or REJECTED)
finsim transfer \
  --network sandbox \
  --from bank-a:ACC-1 --to bank-b:ACC-2 \
  --amount 50.00 --currency USD \
  --reference DEMO-002

# 4. Inspect the trace: shows debit succeeded, credit timed out, and transfer state is UNKNOWN
finsim trace <transactionId>

# 5. Retrying while UNKNOWN is blocked with 409 RECONCILIATION_REQUIRED
# Remove the fault rule:
finsim fault remove <faultId>

# 6. Reconcile the uncertain transfer via participant status query (ADR 0001):
finsim resolve <transactionId>

# 7. Check the final trace: shows the query outcome and transition to COMPLETED or REJECTED
finsim trace <transactionId>
```

### Declarative Scenario DSL & Deterministic Replay

To run reproducible multi-step chaos workflows declaratively from YAML or JSON (including stage-targeted faults like `RESPONSE_LOST_AFTER_PROCESSING` and virtual-clock `startTime` / `ADVANCE_TIME` time-travel steps) and verify canonical trace + exact `BigDecimal` balance equivalence across isolated runs:

```bash
# Run the built-in lost-credit timeout & ADR 0001 recovery scenario with isolated replay verification
finsim scenario run docs/scenarios/lost-credit-timeout-and-recovery.yaml --verify-replay

# Machine-readable JSON summary (supports --live for single-pass wall-clock execution against a running API server;
# scenarios containing ADVANCE_TIME steps require offline/in-memory mode and are rejected under --live)
finsim scenario run docs/scenarios/lost-credit-timeout-and-recovery.yaml --verify-replay --json
```

See [docs/scenarios/lost-credit-timeout-and-recovery.yaml](scenarios/lost-credit-timeout-and-recovery.yaml) for a complete `finsim/scenario/v1` example and [architecture/virtual-clock.md](architecture/virtual-clock.md) for the deterministic Virtual Clock and Two Clocks architecture.

---

## 5. Connect Your Own Institution

You can implement the `finsim/v1` participant contract in any language:
1. Implement the four endpoints described in [contract-v1.md](contract-v1.md):
   - `GET /finsim/v1/institution/health`
   - `GET /finsim/v1/institution/capabilities`
   - `POST /finsim/v1/payments`
   - `GET /finsim/v1/payments/{transactionId}?leg=...`
2. Register your institution using `finsim register` or `POST /api/v1/institutions`.
3. Add it to a network using `finsim join` or `POST /api/v1/networks/{networkId}/members`.

---

## What's Next

- See [`web/README.md`](../web/README.md) to run the browser Simulation Cockpit (Demo Mode or Live API).
- See [`site/README.md`](../site/README.md) to run or export the Next.js Public Website & Docs Hub.
- See [deployment-oracle-cloud.md](deployment-oracle-cloud.md) for production Docker Compose + Caddy deployment.
- See [architecture/virtual-clock.md](architecture/virtual-clock.md) for the Virtual Clock and Two Clocks deterministic simulation architecture.
- See [registry.md](registry.md) for details on registry APIs and SSRF URL protection.
- See [database.md](database.md) for database schema, Flyway migrations, and Testcontainers setup.
- See [roadmap.md](roadmap.md) for the long-term roadmap beyond Milestone 1.
- See [CONTRIBUTING.md](../CONTRIBUTING.md) to contribute code or sample banks.
