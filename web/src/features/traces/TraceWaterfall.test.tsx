// @vitest-environment jsdom
import { cleanup, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { TraceResponse, TransferResponse } from "@/api/types";
import { renderWithProviders } from "@/test/renderWithProviders";
import { TraceWaterfall } from "./TraceWaterfall";

const unknownTransfer: TransferResponse = {
  transactionId: "tx-unknown",
  state: "UNKNOWN",
  currentStage: "CREDIT_LEG",
  reasonCode: null,
  emittedBy: null,
  pendingAction: "RETRY_CREDIT",
  needsManualReview: false,
  from: { institutionId: "bank-a", accountReference: "ACC-1" },
  to: { institutionId: "bank-b", accountReference: "ACC-2" },
  money: { amount: "50.00", currency: "USD" },
  reference: "TIMEOUT-DEMO",
  stageHistory: [],
  provenance: "SYNTHETIC",
};

const trace: TraceResponse = {
  transactionId: unknownTransfer.transactionId,
  events: [
    {
      at: "2026-12-09T10:00:00Z",
      kind: "OUTBOUND_CALL",
      stage: "CREDIT",
      target: "bank-b",
      request: { transactionId: "tx-unknown", amount: "50.00" },
      response: { status: "TIMEOUT" },
      durationMs: 1200,
    },
    {
      at: "2026-12-09T10:00:01Z",
      kind: "STATE_CHANGE",
      stage: "CREDIT",
      fromState: "IN_PROGRESS",
      toState: "UNKNOWN",
    },
  ],
};

const resolvedTransfer: TransferResponse = {
  ...unknownTransfer,
  state: "COMPLETED",
  currentStage: "RESOLUTION",
  pendingAction: "NONE",
};

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("TraceWaterfall", () => {
  it("shows lifecycle, UNKNOWN guidance, and the resolve action", async () => {
    const user = userEvent.setup();
    const onResolve = vi.fn();
    renderWithProviders(
      <TraceWaterfall mode="live" transfer={unknownTransfer} trace={trace} onResolve={onResolve} />,
    );

    expect(screen.getByText("Lifecycle")).toBeInTheDocument();
    expect(screen.getAllByText("UNKNOWN").length).toBeGreaterThan(0);
    expect(screen.getByText(/Outcome uncertain — retries blocked/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Resolve Transfer" }));
    expect(onResolve).toHaveBeenCalledWith("tx-unknown");
  });

  it("renders a normal completed lifecycle and the transition resolved from UNKNOWN", () => {
    renderWithProviders(
      <TraceWaterfall
        mode="live"
        transfer={resolvedTransfer}
        trace={{
          transactionId: resolvedTransfer.transactionId,
          events: [
            {
              at: "2026-12-09T10:00:02Z",
              kind: "STATE_CHANGE",
              stage: "RESOLUTION",
              fromState: "UNKNOWN",
              toState: "COMPLETED",
            },
          ],
        }}
      />,
    );

    expect(screen.getByText("Lifecycle")).toBeInTheDocument();
    expect(screen.getAllByText("COMPLETED").length).toBeGreaterThan(0);
    const resolvedTransition = screen
      .getAllByText((_, element) => {
        const text = element?.textContent?.replace(/\s+/g, " ").trim() ?? "";
        return text.startsWith("RESOLUTION: UNKNOWN") && text.endsWith("COMPLETED");
      })
      .find((element) => element.classList.contains("truncate"));
    expect(resolvedTransition).toBeInTheDocument();
  });

  it("expands and collapses request and response JSON payloads", async () => {
    const user = userEvent.setup();
    renderWithProviders(
      <TraceWaterfall mode="live" transfer={unknownTransfer} trace={trace} />,
    );

    await user.click(screen.getByRole("button", { name: /Expand All/ }));
    expect(screen.getByText(/\"transactionId\": \"tx-unknown\"/)).toBeInTheDocument();
    expect(screen.getByText(/\"status\": \"TIMEOUT\"/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /Collapse All/ }));
    expect(screen.queryByText(/\"transactionId\": \"tx-unknown\"/)).not.toBeInTheDocument();
  });

  it("copies the trace command and exports the current transfer as JSON", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText },
    });
    const createObjectURL = vi.fn(() => "blob:test");
    const revokeObjectURL = vi.fn();
    vi.stubGlobal("URL", {
      ...URL,
      createObjectURL,
      revokeObjectURL,
    });
    const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});

    renderWithProviders(
      <TraceWaterfall mode="live" transfer={unknownTransfer} trace={trace} />,
    );
    await user.click(screen.getByRole("button", { name: "Copy cURL" }));
    expect(writeText).toHaveBeenCalledWith(
      `curl -s ${window.location.origin}/api/v1/transfers/${unknownTransfer.transactionId}/trace | jq`,
    );

    await user.click(screen.getByRole("button", { name: "Export JSON" }));
    expect(createObjectURL).toHaveBeenCalledOnce();
    expect(click).toHaveBeenCalledOnce();
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:test");
  });
});
