// @vitest-environment jsdom
import { cleanup, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { TransferResponse } from "@/api/types";
import { renderWithProviders } from "@/test/renderWithProviders";
import { TracesView } from "./TracesView";

const { api } = vi.hoisted(() => ({
  api: {
    getTrace: vi.fn(),
    getTransfer: vi.fn(),
    resolveTransfer: vi.fn(),
  },
}));

vi.mock("@/api/client", () => ({
  createFinSimApi: () => api,
  getStoredOperatorToken: () => null,
}));

const tx: TransferResponse = {
  transactionId: "tx-trace-test",
  state: "COMPLETED",
  currentStage: "COMPLETED",
  reasonCode: null,
  emittedBy: null,
  pendingAction: "NONE",
  needsManualReview: false,
  from: { institutionId: "bank-a", accountReference: "ACC-1" },
  to: { institutionId: "bank-b", accountReference: "ACC-2" },
  money: { amount: "5.00", currency: "USD" },
  reference: "TRACE-TEST",
  stageHistory: [],
  provenance: "SYNTHETIC",
};

beforeEach(() => {
  vi.clearAllMocks();
  api.getTrace.mockResolvedValue({ transactionId: tx.transactionId, events: [] });
  api.getTransfer.mockResolvedValue(tx);
  api.resolveTransfer.mockResolvedValue(tx);
});

afterEach(() => cleanup());

describe("TracesView", () => {
  it("shows a trace fetch error and lookup not-found error", async () => {
    const user = userEvent.setup();
    api.getTrace.mockRejectedValueOnce(new Error("trace service unavailable"));
    api.getTransfer.mockRejectedValueOnce(new Error("transfer not found"));
    renderWithProviders(
      <TracesView
        mode="live"
        history={[tx]}
        selected={tx}
        onSelect={vi.fn()}
        onUpdate={vi.fn()}
      />,
    );

    expect(await screen.findByText(/Could not fetch trace.*trace service unavailable/)).toBeInTheDocument();
    await user.type(screen.getByRole("textbox", { name: "Lookup transactionId" }), "missing");
    await user.click(screen.getByRole("button", { name: "Search transfer" }));
    expect(await screen.findByText("transfer not found")).toBeInTheDocument();
    await waitFor(() => expect(api.getTransfer).toHaveBeenCalledWith("missing"));
  });
});
