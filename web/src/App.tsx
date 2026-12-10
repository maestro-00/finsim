import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Activity,
  GitFork,
  Menu,
  Moon,
  Network as NetworkIcon,
  RotateCcw,
  ShieldAlert,
  Sun,
  Workflow,
  X,
} from "lucide-react";
import { useEffect, useState } from "react";
import {
  clearStoredOperatorToken,
  createFinSimApi,
  getStoredApiBaseUrl,
  getStoredOperatorToken,
  setStoredApiBaseUrl,
  setStoredOperatorToken,
} from "@/api/client";
import {
  INITIAL_READ_ONLY_GUARD_STATE,
  type ReadOnlyGuardState,
  reduceReadOnlyGuardState,
  subscribeApiAuthEvents,
} from "@/api/readOnlyGuard";
import type { ConnectionMode, TransferResponse } from "@/api/types";
import { VirtualClockWidget } from "@/components/clock/VirtualClockWidget";
import { LiveApiControl } from "@/components/live/LiveApiControl";
import { SyntheticBadge } from "@/components/shared/StateBadge";
import { ToastProvider, useToast } from "@/components/shared/Toast";
import { FaultsView } from "@/features/faults/FaultsView";
import { NetworkView } from "@/features/network/NetworkView";
import { TracesView } from "@/features/traces/TracesView";
import { WorkbenchView } from "@/features/workbench/WorkbenchView";
import {
  clearTransferHistory,
  loadTransferHistory,
  saveTransferHistory,
  upsertTransferInList,
} from "@/lib/historyStorage";
import { cn } from "@/lib/utils";
import { resetDemoEngine } from "@/mocks/demoEngine";

type TabId = "workbench" | "traces" | "faults" | "network";

const NAV_ITEMS: { id: TabId; label: string; icon: typeof Workflow }[] = [
  { id: "workbench", label: "Workbench", icon: Workflow },
  { id: "traces", label: "Traces", icon: Activity },
  { id: "faults", label: "Fault Rules", icon: ShieldAlert },
  { id: "network", label: "Network", icon: NetworkIcon },
];

function AppContent() {
  const queryClient = useQueryClient();
  const { showToast } = useToast();

  const initialUrlState = new URLSearchParams(window.location.search);
  const requestedMode = initialUrlState.get("mode");
  const initialMode: ConnectionMode =
    requestedMode === "live" || requestedMode === "demo"
      ? requestedMode
      : import.meta.env.VITE_DEFAULT_MODE === "live"
        ? "live"
        : "demo";
  const requestedTab = initialUrlState.get("tab");
  const initialTab: TabId = NAV_ITEMS.some((item) => item.id === requestedTab)
    ? (requestedTab as TabId)
    : "workbench";
  const linkedTransactionId = initialUrlState.get("transactionId");

  const [tab, setTab] = useState<TabId>(initialTab);
  const [mode, setMode] = useState<ConnectionMode>(initialMode);
  const [dark, setDark] = useState(() => {
    try {
      const saved = window.localStorage.getItem("finsim-theme");
      return saved ? saved === "dark" : true;
    } catch {
      return true;
    }
  });
  const [networkId, setNetworkId] = useState("sandbox");

  // Runtime Base URL and session-only Operator Token for Live Mode
  const [apiBaseUrl, setApiBaseUrl] = useState(() => getStoredApiBaseUrl());
  const [operatorToken, setOperatorToken] = useState(() => getStoredOperatorToken());
  const [guardState, setGuardState] = useState<ReadOnlyGuardState>(
    INITIAL_READ_ONLY_GUARD_STATE,
  );
  const [history, setHistory] = useState<TransferResponse[]>(() =>
    loadTransferHistory(initialMode, getStoredApiBaseUrl()),
  );
  const [activeTransfer, setActiveTransfer] = useState<TransferResponse | null>(() => {
    const initial = loadTransferHistory(initialMode, getStoredApiBaseUrl());
    if (linkedTransactionId) {
      return initial.find((transfer) => transfer.transactionId === linkedTransactionId) ?? null;
    }
    return initial[0] ?? null;
  });

  // Responsive sidebar state
  const [sidebarOpen, setSidebarOpen] = useState(false);

  const [isUrlPopoverOpen, setIsUrlPopoverOpen] = useState(false);
  const [focusTokenOnOpen, setFocusTokenOnOpen] = useState(false);

  useEffect(() => {
    if (!sidebarOpen) return;
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setSidebarOpen(false);
    };
    document.addEventListener("keydown", handleKeyDown);
    return () => document.removeEventListener("keydown", handleKeyDown);
  }, [sidebarOpen]);

  useEffect(() => {
    document.documentElement.classList.toggle("dark", dark);
    try {
      window.localStorage.setItem("finsim-theme", dark ? "dark" : "light");
    } catch {
      // ignore storage errors
    }
  }, [dark]);

  useEffect(() => {
    if (mode !== "live") {
      setGuardState(INITIAL_READ_ONLY_GUARD_STATE);
      return;
    }
    setGuardState(INITIAL_READ_ONLY_GUARD_STATE);
    return subscribeApiAuthEvents((event) => {
      setGuardState((prev) => reduceReadOnlyGuardState(prev, event));
    });
  }, [mode, apiBaseUrl]);

  // Health check polling for Live API mode (every 15s)
  const healthQuery = useQuery({
    queryKey: ["health", mode, apiBaseUrl],
    queryFn: () => createFinSimApi(mode, apiBaseUrl).checkHealth(),
    refetchInterval: mode === "live" ? 15000 : false,
    enabled: mode === "live",
  });

  const networksQuery = useQuery({
    queryKey: ["networks", mode, apiBaseUrl],
    queryFn: () => createFinSimApi(mode, apiBaseUrl).listNetworks(),
  });

  const upsertTransfer = (tx: TransferResponse) => {
    setActiveTransfer(tx);
    setHistory((prev) => {
      const next = upsertTransferInList(prev, tx);
      saveTransferHistory(mode, next, apiBaseUrl);
      return next;
    });
  };

  const handleClearHistory = () => {
    setHistory([]);
    setActiveTransfer(null);
    clearTransferHistory(mode, apiBaseUrl);
    showToast("Cleared recent transfer list", "info");
  };

  const handleModeChange = (nextMode: ConnectionMode) => {
    setMode(nextMode);
    setIsUrlPopoverOpen(false);
    setFocusTokenOnOpen(false);
    setGuardState(INITIAL_READ_ONLY_GUARD_STATE);
    const loaded = loadTransferHistory(nextMode, apiBaseUrl);
    setHistory(loaded);
    setActiveTransfer(loaded[0] ?? null);
    setNetworkId("sandbox");
    queryClient.clear();
    showToast(`Switched to ${nextMode === "live" ? "Live API" : "Demo"} mode`, "info");
  };

  const handleResetDemo = () => {
    resetDemoEngine();
    clearTransferHistory("demo");
    setActiveTransfer(null);
    setHistory([]);
    setNetworkId("sandbox");
    queryClient.invalidateQueries();
    showToast("Demo balances, faults, and history reset", "info");
  };

  const handleSaveLiveConnection = (trimmedUrl: string, trimmedToken: string) => {
    setStoredApiBaseUrl(trimmedUrl);
    setApiBaseUrl(trimmedUrl);
    setStoredOperatorToken(trimmedToken);
    setOperatorToken(trimmedToken);
    setGuardState(INITIAL_READ_ONLY_GUARD_STATE);
    setIsUrlPopoverOpen(false);
    setFocusTokenOnOpen(false);
    if (mode === "live") {
      const loaded = loadTransferHistory("live", trimmedUrl);
      setHistory(loaded);
      setActiveTransfer(loaded[0] ?? null);
    }
    queryClient.invalidateQueries();
    showToast(
      trimmedToken
        ? `Live API updated (${trimmedUrl || "default (proxy)"} · session token set)`
        : `API Base URL updated: ${trimmedUrl || "default (proxy)"}`,
      "info",
    );
  };

  const handleClearOperatorToken = () => {
    clearStoredOperatorToken();
    setOperatorToken("");
    setGuardState(INITIAL_READ_ONLY_GUARD_STATE);
    queryClient.invalidateQueries();
    showToast("Cleared session operator token", "info");
  };

  const handleDisconnectLive = () => {
    clearStoredOperatorToken();
    setOperatorToken("");
    setGuardState(INITIAL_READ_ONLY_GUARD_STATE);
    setIsUrlPopoverOpen(false);
    setFocusTokenOnOpen(false);
    setMode("demo");
    setHistory([]);
    setActiveTransfer(null);
    setNetworkId("sandbox");
    queryClient.clear();
    showToast("Disconnected Live API and cleared session token", "info");
  };

  const handleOpenLiveAuth = () => {
    setFocusTokenOnOpen(true);
    setIsUrlPopoverOpen(true);
  };

  const renderNavLinks = () => (
    <nav className="flex-1 space-y-1">
      {NAV_ITEMS.map((item) => {
        const Icon = item.icon;
        const active = tab === item.id;
        return (
          <button
            key={item.id}
            type="button"
            onClick={() => {
              setTab(item.id);
              setSidebarOpen(false);
            }}
            className={cn(
              "flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-xs font-medium transition",
              active
                ? "bg-signal-500/15 text-signal-700 dark:text-signal-300"
                : "text-slate-600 hover:bg-slate-100 dark:text-slate-400 dark:hover:bg-slate-800/70",
            )}
          >
            <Icon className="h-4 w-4" />
            {item.label}
          </button>
        );
      })}
    </nav>
  );

  return (
    <div className="flex min-h-screen bg-slate-50 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      {/* Mobile Sidebar Backdrop */}
      {sidebarOpen && (
        <div
          role="button"
          tabIndex={0}
          aria-label="Close navigation"
          onClick={() => setSidebarOpen(false)}
          onKeyDown={(e) => {
            if (e.key === "Enter" || e.key === " ") setSidebarOpen(false);
          }}
          className="fixed inset-0 z-40 bg-slate-900/60 backdrop-blur-sm md:hidden"
        />
      )}

      {/* Mobile Drawer Sidebar */}
      <aside
        className={cn(
          "fixed inset-y-0 left-0 z-50 flex w-64 flex-col border-r border-slate-200 bg-white p-3 shadow-2xl transition-transform duration-200 ease-in-out dark:border-slate-800 dark:bg-slate-900 md:hidden",
          sidebarOpen ? "translate-x-0" : "-translate-x-full",
        )}
      >
        <div className="mb-5 flex items-center justify-between px-2 pt-1">
          <div className="flex items-center gap-2">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-signal-600 text-white dark:bg-signal-500 dark:text-slate-950">
              <GitFork className="h-4 w-4" />
            </div>
            <div>
              <div className="text-sm font-bold tracking-tight">FinSim</div>
              <div className="font-mono text-[10px] text-slate-500">Cockpit v0.1</div>
            </div>
          </div>
          <button
            type="button"
            onClick={() => setSidebarOpen(false)}
            className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-600 dark:hover:bg-slate-800 dark:hover:text-slate-200"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {renderNavLinks()}
      </aside>

      {/* Desktop Persistent Sidebar */}
      <aside className="hidden w-56 shrink-0 flex-col border-r border-slate-200 bg-white p-3 dark:border-slate-800 dark:bg-slate-900/60 md:flex">
        <div className="mb-5 flex items-center gap-2 px-2 pt-1">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-signal-600 text-white dark:bg-signal-500 dark:text-slate-950">
            <GitFork className="h-4 w-4" />
          </div>
          <div>
            <div className="text-sm font-bold tracking-tight">FinSim</div>
            <div className="font-mono text-[10px] text-slate-500">Cockpit v0.1</div>
          </div>
        </div>

        {renderNavLinks()}
      </aside>

      {/* Main Content */}
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Top Bar */}
        <header className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 bg-white px-5 py-3 dark:border-slate-800 dark:bg-slate-900/60">
          <div className="flex items-center gap-2.5">
            {/* Hamburger button on mobile */}
            <button
              type="button"
              onClick={() => setSidebarOpen(true)}
              className="mr-1 rounded-lg border border-slate-200 p-1.5 text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800 md:hidden"
              title="Open menu"
            >
              <Menu className="h-4 w-4" />
            </button>

            {(networksQuery.data?.length ?? 0) > 1 ? (
              <>
                <label
                  htmlFor="active-network"
                  className="font-mono text-xs font-semibold text-slate-500"
                >
                  network:
                </label>
                <select
                  id="active-network"
                  name="networkId"
                  value={networkId}
                  onChange={(e) => setNetworkId(e.target.value)}
                  className="rounded-md border border-slate-200 bg-slate-100 px-2 py-0.5 font-mono text-xs font-semibold dark:border-slate-700 dark:bg-slate-800"
                >
                  {(networksQuery.data ?? []).map((n) => (
                    <option key={n.id} value={n.id}>
                      {n.id}
                    </option>
                  ))}
                </select>
              </>
            ) : (
              <>
                <span className="font-mono text-xs font-semibold text-slate-500">
                  network:
                </span>
                <span className="rounded-md border border-slate-200 bg-slate-100 px-2 py-0.5 font-mono text-xs font-semibold dark:border-slate-700 dark:bg-slate-800">
                  {networkId}
                </span>
              </>
            )}
            <SyntheticBadge />
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {/* Virtual Clock Readout & Controls */}
            <VirtualClockWidget mode={mode} apiBaseUrl={apiBaseUrl} />

            {/* Dual-Mode Switcher */}
            <div className="inline-flex rounded-lg border border-slate-200 bg-slate-100 p-0.5 text-xs dark:border-slate-700 dark:bg-slate-950">
              <button
                type="button"
                onClick={() => handleModeChange("demo")}
                className={cn(
                  "rounded-md px-2.5 py-1 font-medium transition",
                  mode === "demo"
                    ? "bg-white text-slate-900 shadow-sm dark:bg-signal-500 dark:text-slate-950"
                    : "text-slate-500 hover:text-slate-800 dark:hover:text-slate-200",
                )}
              >
                Demo Mode
              </button>
              <button
                type="button"
                onClick={() => handleModeChange("live")}
                className={cn(
                  "rounded-md px-2.5 py-1 font-medium transition",
                  mode === "live"
                    ? "bg-white text-slate-900 shadow-sm dark:bg-emerald-600 dark:text-white"
                    : "text-slate-500 hover:text-slate-800 dark:hover:text-slate-200",
                )}
              >
                Live API
              </button>
            </div>

            {/* Live Mode Health Status, Read-Only Badge & Connection Popover */}
            {mode === "live" && (
              <LiveApiControl
                apiBaseUrl={apiBaseUrl}
                operatorToken={operatorToken}
                isHealthy={healthQuery.data === true}
                guardState={guardState}
                isOpen={isUrlPopoverOpen}
                focusTokenOnOpen={focusTokenOnOpen}
                onOpenChange={(open) => {
                  setIsUrlPopoverOpen(open);
                  if (!open) {
                    setFocusTokenOnOpen(false);
                  }
                }}
                onSaveConnection={handleSaveLiveConnection}
                onClearToken={handleClearOperatorToken}
                onDisconnect={handleDisconnectLive}
              />
            )}

            {mode === "demo" && (
              <button
                type="button"
                onClick={handleResetDemo}
                className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
                title="Reset Demo balances, faults, and transfers"
              >
                <RotateCcw className="h-3.5 w-3.5" />
                Reset
              </button>
            )}

            <button
              type="button"
              onClick={() => setDark((d) => !d)}
              className="rounded-lg border border-slate-200 p-1.5 text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
              title="Toggle theme"
            >
              {dark ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
            </button>
          </div>
        </header>

        <main className="flex-1 p-5">
          {tab === "workbench" && (
            <WorkbenchView
              mode={mode}
              networkId={networkId}
              activeTransfer={activeTransfer}
              onTransferCreated={upsertTransfer}
              onOpenLiveAuth={handleOpenLiveAuth}
            />
          )}
          {tab === "traces" && (
            <TracesView
              mode={mode}
              history={history}
              selected={activeTransfer}
              onSelect={setActiveTransfer}
              onUpdate={upsertTransfer}
              onClearHistory={handleClearHistory}
              onOpenLiveAuth={handleOpenLiveAuth}
            />
          )}
          {tab === "faults" && (
            <FaultsView mode={mode} onOpenLiveAuth={handleOpenLiveAuth} />
          )}
          {tab === "network" && (
            <NetworkView
              mode={mode}
              networkId={networkId}
              onSelectNetwork={(id) => {
                setNetworkId(id);
                showToast(`Switched active network to ${id}`, "info");
              }}
              onOpenLiveAuth={handleOpenLiveAuth}
            />
          )}
        </main>
      </div>
    </div>
  );
}

export function App() {
  return (
    <ToastProvider>
      <AppContent />
    </ToastProvider>
  );
}
