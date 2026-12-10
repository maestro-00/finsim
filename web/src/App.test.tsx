// @vitest-environment jsdom
import { cleanup, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { TransferResponse } from "@/api/types";
import { getHistoryStorageKey } from "@/lib/historyStorage";
import { renderWithProviders } from "@/test/renderWithProviders";
import { App } from "./App";

const { api } = vi.hoisted(() => ({
  api: { listNetworks: vi.fn(), checkHealth: vi.fn() },
}));

vi.mock("@/api/client", () => ({
  createFinSimApi: () => api,
  getStoredApiBaseUrl: () => "",
  getStoredOperatorToken: () => "",
  setStoredApiBaseUrl: vi.fn(),
  setStoredOperatorToken: vi.fn(),
  clearStoredOperatorToken: vi.fn(),
}));

vi.mock("@/features/workbench/WorkbenchView", () => ({
  WorkbenchView: ({ mode, activeTransfer }: { mode: string; activeTransfer: TransferResponse | null }) => (
    <div data-testid="workbench-state" data-mode={mode}>
      {activeTransfer?.transactionId ?? "no-active-transfer"}
    </div>
  ),
}));
vi.mock("@/features/traces/TracesView", () => ({
  TracesView: ({ selected }: { selected: TransferResponse | null }) => (
    <div data-testid="traces-state">{selected?.transactionId ?? "no-selected-transfer"}</div>
  ),
}));
vi.mock("@/features/faults/FaultsView", () => ({ FaultsView: () => <div>Fault view</div> }));
vi.mock("@/features/network/NetworkView", () => ({ NetworkView: () => <div>Network view</div> }));
vi.mock("@/components/clock/VirtualClockWidget", () => ({
  VirtualClockWidget: () => <div data-testid="virtual-clock" />,
}));

const savedTransfer: TransferResponse = {
  transactionId: "tx-restored",
  state: "COMPLETED",
  currentStage: "COMPLETED",
  reasonCode: null,
  emittedBy: null,
  pendingAction: "NONE",
  needsManualReview: false,
  from: { institutionId: "bank-a", accountReference: "ACC-1" },
  to: { institutionId: "bank-b", accountReference: "ACC-2" },
  money: { amount: "15.00", currency: "USD" },
  reference: "RESTORE",
  stageHistory: [],
  provenance: "SYNTHETIC",
};

beforeEach(() => {
  vi.clearAllMocks();
  window.localStorage.clear();
  window.sessionStorage.clear();
  document.documentElement.classList.remove("dark");
  api.listNetworks.mockResolvedValue([]);
  api.checkHealth.mockResolvedValue(true);
});

afterEach(() => {
  cleanup();
  window.history.replaceState({}, "", "/");
  window.localStorage.clear();
  window.sessionStorage.clear();
});

describe("App shell", () => {
  it("switches between Demo and Live API and restores saved transfer history", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(
      getHistoryStorageKey("live"),
      JSON.stringify([savedTransfer]),
    );
    renderWithProviders(<App />);
    expect(screen.getByTestId("workbench-state")).toHaveAttribute("data-mode", "demo");

    await user.click(screen.getByRole("button", { name: "Live API" }));
    await waitFor(() =>
      expect(screen.getByTestId("workbench-state")).toHaveAttribute("data-mode", "live"),
    );
    expect(screen.getByTestId("workbench-state")).toHaveTextContent("tx-restored");
    await user.click(screen.getByRole("button", { name: "Demo Mode" }));
    expect(screen.getByTestId("workbench-state")).toHaveAttribute("data-mode", "demo");
  });

  it("restores mode, tab, and selected transfer from a deep link", () => {
    window.localStorage.setItem(
      getHistoryStorageKey("live"),
      JSON.stringify([savedTransfer]),
    );
    window.history.replaceState(
      {},
      "",
      `/?mode=live&tab=traces&transactionId=${savedTransfer.transactionId}`,
    );

    renderWithProviders(<App />);

    expect(screen.getByTestId("traces-state")).toHaveTextContent("tx-restored");
    expect(screen.getByRole("button", { name: "Live API" })).toHaveClass("bg-white");
  });

  it("persists the selected theme", async () => {
    const user = userEvent.setup();
    renderWithProviders(<App />);
    await user.click(screen.getByTitle("Toggle theme"));
    await waitFor(() => expect(window.localStorage.getItem("finsim-theme")).toBe("light"));
    expect(document.documentElement).not.toHaveClass("dark");
  });

  it("closes the mobile drawer and Live API URL popover with Escape", async () => {
    const user = userEvent.setup();
    renderWithProviders(<App />);

    await user.click(screen.getByTitle("Open menu"));
    expect(screen.getByRole("button", { name: "Close navigation" })).toBeInTheDocument();
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("button", { name: "Close navigation" })).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Live API" }));
    await user.click(screen.getByRole("button", { name: "Configure Live API connection and Operator Token" }));
    expect(screen.getByRole("dialog", { name: "Live API Connection Settings" })).toBeInTheDocument();
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("dialog", { name: "Live API Connection Settings" })).not.toBeInTheDocument();
  });
});
