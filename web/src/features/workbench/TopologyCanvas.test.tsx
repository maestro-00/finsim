// @vitest-environment jsdom
import { cleanup, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { FaultRuleDto, Institution, TransferResponse } from "@/api/types";
import { renderWithProviders } from "@/test/renderWithProviders";
import { TopologyCanvas } from "./TopologyCanvas";

vi.mock("@xyflow/react", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@xyflow/react")>();
  return {
    ...actual,
    Handle: () => null,
    Background: () => null,
    Controls: () => null,
    useReactFlow: () => ({ fitView: vi.fn() }),
    ReactFlow: ({
      nodes,
      edges,
      nodeTypes,
      children,
    }: {
      nodes: { id: string; type?: string; data: unknown }[];
      edges: { id: string; label?: string }[];
      nodeTypes: Record<string, React.ComponentType<{ data: unknown }>>;
      children: React.ReactNode;
    }) => (
      <div>
        {nodes.map((node) => {
          const NodeComponent = nodeTypes[node.type ?? ""];
          return NodeComponent ? <NodeComponent key={node.id} data={node.data} /> : null;
        })}
        {edges.map((edge) => edge.label && <span key={edge.id}>{edge.label}</span>)}
        {children}
      </div>
    ),
  };
});

const participants: Institution[] = [
  {
    id: "bank-a",
    name: "Bank A",
    type: "BANK",
    baseUrl: "http://bank-a",
    capabilities: ["ACCOUNT_DEBIT", "ACCOUNT_CREDIT"],
    status: "ACTIVE",
    provenance: "SYNTHETIC",
  },
  {
    id: "bank-b",
    name: "Bank B",
    type: "BANK",
    baseUrl: "http://bank-b",
    capabilities: ["ACCOUNT_DEBIT", "ACCOUNT_CREDIT"],
    status: "ACTIVE",
    provenance: "SYNTHETIC",
  },
];

const selfTransfer: TransferResponse = {
  transactionId: "tx-self",
  state: "COMPLETED",
  currentStage: "COMPLETED",
  reasonCode: null,
  emittedBy: null,
  pendingAction: "NONE",
  needsManualReview: false,
  from: { institutionId: "bank-a", accountReference: "ACC-1" },
  to: { institutionId: "bank-a", accountReference: "ACC-2" },
  money: { amount: "12.00", currency: "USD" },
  reference: "SELF",
  stageHistory: [],
  provenance: "SYNTHETIC",
};

afterEach(() => {
  cleanup();
  document.documentElement.classList.remove("dark");
});

describe("TopologyCanvas", () => {
  it("shows both DEBIT and CREDIT badges for a same institution transfer", () => {
    renderWithProviders(
      <TopologyCanvas
        participants={participants}
        faults={[]}
        activeTransfer={selfTransfer}
        onQuickToggleTimeout={vi.fn()}
      />,
    );

    expect(screen.getByText("DEBIT / CREDIT")).toBeInTheDocument();
  });

  it("quick toggle targets the selected institution's TIMEOUT fault", async () => {
    const user = userEvent.setup();
    const onQuickToggleTimeout = vi.fn();
    const faults: FaultRuleDto[] = [
      { faultId: "delay-b", target: "bank-b", type: "DELAY" },
      { faultId: "timeout-a", target: "bank-a", type: "TIMEOUT" },
    ];
    renderWithProviders(
      <TopologyCanvas
        participants={participants}
        faults={faults}
        activeTransfer={null}
        onQuickToggleTimeout={onQuickToggleTimeout}
      />,
    );

    await user.click(screen.getByRole("button", { name: "Clear TIMEOUT" }));
    await user.click(screen.getByRole("button", { name: "+ Inject TIMEOUT" }));
    expect(onQuickToggleTimeout.mock.calls).toEqual([["bank-a"], ["bank-b"]]);
  });
});
