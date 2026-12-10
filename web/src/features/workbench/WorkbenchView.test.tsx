// @vitest-environment jsdom
import { cleanup, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { TransferResponse } from "@/api/types";
import { renderWithProviders } from "@/test/renderWithProviders";
import { WorkbenchView } from "./WorkbenchView";

vi.mock("@xyflow/react", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@xyflow/react")>();
  return {
    ...actual,
    Handle: () => null,
    Background: () => null,
    Controls: () => null,
    useReactFlow: () => ({ fitView: vi.fn() }),
    ReactFlow: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
  };
});

const { api } = vi.hoisted(() => ({
  api: {
    getNetworkDirectory: vi.fn(),
    listFaults: vi.fn(),
    getTrace: vi.fn(),
    clearFaults: vi.fn(),
    addFault: vi.fn(),
    deleteFault: vi.fn(),
    createTransfer: vi.fn(),
    resolveTransfer: vi.fn(),
  },
}));

vi.mock("@/api/client", () => ({
  createFinSimApi: () => api,
  getStoredOperatorToken: () => null,
}));

const completed: TransferResponse = {
  transactionId: "tx-happy",
  state: "COMPLETED",
  currentStage: "COMPLETED",
  reasonCode: null,
  emittedBy: null,
  pendingAction: "NONE",
  needsManualReview: false,
  from: { institutionId: "bank-a", accountReference: "ACC-1" },
  to: { institutionId: "bank-b", accountReference: "ACC-2" },
  money: { amount: "100.00", currency: "USD" },
  reference: "HAPPY-PATH",
  stageHistory: [],
  provenance: "SYNTHETIC",
};

const unknown: TransferResponse = {
  ...completed,
  transactionId: "tx-unknown",
  state: "UNKNOWN",
  currentStage: "CREDIT_LEG",
  pendingAction: "RETRY_CREDIT",
};

function renderWorkbench(activeTransfer: TransferResponse | null = null) {
  const callbacks = { onTransferCreated: vi.fn() };
  function Harness() {
    const [active, setActive] = useState(activeTransfer);
    const onTransferCreated = (transfer: TransferResponse) => {
      callbacks.onTransferCreated(transfer);
      setActive(transfer);
    };
    return (
      <WorkbenchView
        mode="live"
        networkId="sandbox"
        activeTransfer={active}
        onTransferCreated={onTransferCreated}
      />
    );
  }
  return {
    onTransferCreated: callbacks.onTransferCreated,
    ...renderWithProviders(<Harness />),
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  api.getNetworkDirectory.mockResolvedValue({
    networkId: "sandbox",
    name: "Sandbox",
    currencies: ["USD"],
    participants: [],
  });
  api.listFaults.mockResolvedValue([]);
  api.getTrace.mockResolvedValue({ transactionId: "tx-happy", events: [] });
  api.clearFaults.mockResolvedValue(undefined);
  api.addFault.mockResolvedValue({ faultId: "fault-new" });
  api.deleteFault.mockResolvedValue(undefined);
  api.createTransfer.mockResolvedValue(completed);
  api.resolveTransfer.mockResolvedValue(completed);
});

afterEach(() => cleanup());

describe("WorkbenchView workflows", () => {
  it("runs the happy path preset and reports its transfer", async () => {
    const user = userEvent.setup();
    const { onTransferCreated } = renderWorkbench();

    await user.click(screen.getByRole("button", { name: /Happy Path/ }));
    await waitFor(() => expect(api.createTransfer).toHaveBeenCalledOnce());
    expect(api.createTransfer).toHaveBeenCalledWith(
      "sandbox",
      expect.stringMatching(/^happy-/),
      expect.objectContaining({ reference: "HAPPY-PATH" }),
    );
    expect(onTransferCreated).toHaveBeenCalledWith(completed);
  });

  it("runs Timeout → UNKNOWN, exposes resolution, and resolves the transfer", async () => {
    const user = userEvent.setup();
    api.createTransfer.mockResolvedValueOnce(unknown);
    api.resolveTransfer.mockResolvedValueOnce(completed);
    const { onTransferCreated } = renderWorkbench();

    await user.click(screen.getByRole("button", { name: /Timeout → UNKNOWN/ }));
    await screen.findByText(/Outcome uncertain — retries blocked/);
    expect(api.addFault).toHaveBeenCalledWith(
      expect.objectContaining({ target: "bank-b", type: "TIMEOUT", times: 1 }),
    );
    expect(onTransferCreated).toHaveBeenCalledWith(unknown);

    await user.click(screen.getByRole("button", { name: "Resolve Transfer" }));
    await waitFor(() => expect(api.resolveTransfer).toHaveBeenCalledWith("tx-unknown"));
    expect(onTransferCreated).toHaveBeenLastCalledWith(completed);
  });

  it("renders idempotency replay and conflict failures", async () => {
    const user = userEvent.setup();
    api.createTransfer.mockRejectedValueOnce(new Error("409 Idempotency conflict"));
    renderWorkbench();

    await user.click(screen.getByRole("button", { name: "Replay Key" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("409 Idempotency conflict");
    expect(api.createTransfer).toHaveBeenCalledOnce();
  });
});
