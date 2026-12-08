import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Search, Trash2 } from "lucide-react";
import { useState } from "react";
import { createFinSimApi, getStoredOperatorToken } from "@/api/client";
import { formatMutationError, isOperatorGuardError } from "@/api/readOnlyGuard";
import type { ConnectionMode, TransferResponse } from "@/api/types";
import { MutationAlert } from "@/components/shared/MutationAlert";
import { StateBadge } from "@/components/shared/StateBadge";
import { useToast } from "@/components/shared/Toast";
import { TraceWaterfall } from "@/features/traces/TraceWaterfall";
import { cn, formatMoney } from "@/lib/utils";

interface TracesViewProps {
  mode: ConnectionMode;
  history: TransferResponse[];
  selected: TransferResponse | null;
  onSelect: (tx: TransferResponse) => void;
  onUpdate: (tx: TransferResponse) => void;
  onClearHistory?: () => void;
  onOpenLiveAuth?: () => void;
}

export function TracesView({
  mode,
  history,
  selected,
  onSelect,
  onUpdate,
  onClearHistory,
  onOpenLiveAuth,
}: TracesViewProps) {
  const api = createFinSimApi(mode);
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [lookupId, setLookupId] = useState("");
  const [lookupError, setLookupError] = useState<string | null>(null);
  const [resolveErrorState, setResolveErrorState] = useState<{
    message: string;
    isAuthGuard: boolean;
  } | null>(null);

  const traceQuery = useQuery({
    queryKey: ["trace", mode, selected?.transactionId, selected?.state],
    queryFn: () => api.getTrace(selected!.transactionId),
    enabled: Boolean(selected?.transactionId),
  });

  const resolveMutation = useMutation({
    mutationFn: (id: string) => api.resolveTransfer(id),
    onSuccess: (tx) => {
      setResolveErrorState(null);
      onUpdate(tx);
      queryClient.invalidateQueries({ queryKey: ["trace", mode] });
    },
    onError: (err) => {
      const isAuthGuard = isOperatorGuardError(err);
      const msg = formatMutationError(
        err,
        "Resolve failed",
        Boolean(getStoredOperatorToken()),
      );
      setResolveErrorState({ message: msg, isAuthGuard });
      showToast(msg, isAuthGuard ? "warning" : "error");
    },
  });

  const handleLookup = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!lookupId.trim()) return;
    setLookupError(null);
    try {
      const tx = await api.getTransfer(lookupId.trim());
      onUpdate(tx);
      onSelect(tx);
    } catch (err) {
      setLookupError(err instanceof Error ? err.message : "Transfer not found");
    }
  };

  return (
    <div className="grid gap-4 lg:grid-cols-3">
      <div className="space-y-3 rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-sm font-semibold text-slate-900 dark:text-slate-100">
            Transfers & Lookup
          </h2>
          {history.length > 0 && onClearHistory && (
            <button
              type="button"
              onClick={onClearHistory}
              className="inline-flex items-center gap-1 rounded-md border border-slate-200 px-2 py-1 text-[11px] font-medium text-slate-500 transition hover:bg-slate-100 hover:text-slate-700 dark:border-slate-700 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-slate-200"
              title="Clear recent transfer list"
            >
              <Trash2 className="h-3 w-3" />
              Clear
            </button>
          )}
        </div>

        <form onSubmit={handleLookup} className="flex gap-2">
          <input
            id="trace-lookup-id"
            name="transactionId"
            aria-label="Lookup transactionId"
            placeholder="Lookup transactionId..."
            value={lookupId}
            onChange={(e) => setLookupId(e.target.value)}
            className="w-full rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1.5 font-mono text-xs dark:border-slate-700 dark:bg-slate-950"
          />
          <button
            type="submit"
            aria-label="Search transfer"
            className="inline-flex items-center gap-1 rounded-lg bg-signal-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-signal-500 dark:bg-signal-500 dark:text-slate-950 dark:hover:bg-signal-400"
          >
            <Search className="h-3.5 w-3.5" />
          </button>
        </form>

        {lookupError && (
          <p className="font-mono text-xs text-rose-500">{lookupError}</p>
        )}

        <div className="divide-y divide-slate-100 dark:divide-slate-800">
          {history.length === 0 ? (
            <p className="py-6 text-center text-xs text-slate-500">
              No transfers recorded yet. Execute one in Workbench or look up a transactionId above.
            </p>
          ) : (
            history.map((tx) => (
              <button
                key={tx.transactionId}
                type="button"
                onClick={() => onSelect(tx)}
                className={cn(
                  "flex w-full flex-col gap-1 py-2.5 px-2 text-left transition rounded-lg",
                  selected?.transactionId === tx.transactionId
                    ? "bg-signal-500/10"
                    : "hover:bg-slate-50 dark:hover:bg-slate-800/50",
                )}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-mono text-xs font-semibold">
                    {tx.transactionId}
                  </span>
                  <StateBadge state={tx.state} />
                </div>
                <div className="flex items-center justify-between font-mono text-[11px] text-slate-500">
                  <span>
                    {tx.from.institutionId} → {tx.to.institutionId}
                  </span>
                  <span className="tabular-nums">
                    {formatMoney(tx.money.amount, tx.money.currency)}
                  </span>
                </div>
              </button>
            ))
          )}
        </div>
      </div>

      <div className="space-y-3 lg:col-span-2">
        {resolveErrorState && (
          <MutationAlert
            message={resolveErrorState.message}
            isAuthGuard={resolveErrorState.isAuthGuard}
            mode={mode}
            onOpenLiveAuth={onOpenLiveAuth}
          />
        )}
        {selected ? (
          <>
            {traceQuery.isError && (
              <div className="rounded-lg border border-amber-500/30 bg-amber-500/10 px-3 py-2 font-mono text-xs text-amber-700 dark:text-amber-300">
                Could not fetch trace for {selected.transactionId}:{" "}
                {traceQuery.error instanceof Error ? traceQuery.error.message : "Trace unavailable"}
              </div>
            )}
            <TraceWaterfall
              mode={mode}
              transfer={selected}
              trace={traceQuery.data}
              onResolve={(id) => resolveMutation.mutate(id)}
              resolving={resolveMutation.isPending}
            />
          </>
        ) : (
          <div className="rounded-xl border border-dashed border-slate-300 p-10 text-center text-xs text-slate-500 dark:border-slate-800">
            Select a transfer to inspect its execution trace waterfall.
          </div>
        )}
      </div>
    </div>
  );
}
