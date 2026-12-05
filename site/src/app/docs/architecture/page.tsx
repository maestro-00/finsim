import type { Metadata } from "next";
import { DocsShell } from "@/components/DocsShell";

export const metadata: Metadata = {
  title: "Architecture",
  description:
    "Spring Modulith boundaries, PostgreSQL 17 persistence, participant isolation, and Docker Compose topology in FinSim.",
  alternates: { canonical: "/docs/architecture" },
};

export default function ArchitectureDocsPage() {
  return (
    <DocsShell
      title="Architecture"
      description="FinSim enforces strict module boundaries with Spring Modulith and ArchUnit while keeping participant banks decoupled over HTTP."
      sourcePath="docs/database.md"
    >
      <section>
        <h2 className="type-heading">Gradle modules</h2>
        <div className="mt-4 overflow-x-auto">
          <table className="w-full border-collapse text-sm">
            <thead>
              <tr className="border-b border-[var(--border-strong)] text-left text-[var(--muted)]">
                <th className="py-3 pr-4 font-semibold">Module</th>
                <th className="py-3 font-semibold">Responsibility</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--border)]">
              <tr>
                <td className="py-3 pr-4 font-mono">finsim-core</td>
                <td className="py-3">
                  Transfer aggregate root, state machine transitions, idempotency, ADR 0001
                  resolution, and ISO 20022 reason codes.
                </td>
              </tr>
              <tr>
                <td className="py-3 pr-4 font-mono">finsim-registry</td>
                <td className="py-3">
                  Institution and network registration, SSRF protection, and capability-based
                  routing checks.
                </td>
              </tr>
              <tr>
                <td className="py-3 pr-4 font-mono">finsim-sim</td>
                <td className="py-3">
                  Deterministic fault injection rules, seeded PRNG, Scenario DSL runner, and
                  DiscreteVirtualClock foundation.
                </td>
              </tr>
              <tr>
                <td className="py-3 pr-4 font-mono">finsim-api</td>
                <td className="py-3">
                  Spring Boot HTTP controllers, PostgreSQL 17 + Flyway persistence, and execution
                  trace queries.
                </td>
              </tr>
              <tr>
                <td className="py-3 pr-4 font-mono">finsim-cli</td>
                <td className="py-3">
                  Command-line runner for transfers, faults, traces, scenario replay, and{" "}
                  <code className="font-mono">finsim verify --url</code>.
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section>
        <h2 className="type-heading">Participant boundaries</h2>
        <p className="mt-2 text-[var(--muted)]">
          FinSim never mutates an institution&apos;s database directly. Every debit, credit, status
          query, and reversal travels over the versioned <code className="font-mono">finsim/v1</code>{" "}
          HTTP contract, so participants can be written in Java, Python, Node.js, Go, or any other
          runtime.
        </p>
      </section>

      <section>
        <h2 className="type-heading">Persistence and local Compose</h2>
        <p className="mt-2 text-[var(--muted)]">
          PostgreSQL 17 stores transfers, append-only state history, registry records, fault rules,
          trace events, and ATM withdrawal records via Flyway migrations. Running{" "}
          <code className="font-mono">docker compose up -d</code> boots PostgreSQL 17, the FinSim
          API, two Java sample banks (<code className="font-mono">bank-a</code> and{" "}
          <code className="font-mono">bank-b</code>), and the Java ATM participant (
          <code className="font-mono">atm-01</code>) seeded into the{" "}
          <code className="font-mono">sandbox</code> network.
        </p>
      </section>
    </DocsShell>
  );
}
