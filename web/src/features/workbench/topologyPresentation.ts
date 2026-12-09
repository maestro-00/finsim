import type { FaultRuleDto, FaultType, TransferResponse } from "@/api/types";

export function findTimeoutFaultForTarget(
  faults: FaultRuleDto[],
  target: string,
): FaultRuleDto | undefined {
  return faults.find((fault) => fault.target === target && fault.type === "TIMEOUT");
}

export function summarizeFaultTypes(faults: FaultRuleDto[]): { type: FaultType; count: number }[] {
  const counts = new Map<FaultType, number>();
  for (const fault of faults) counts.set(fault.type, (counts.get(fault.type) ?? 0) + 1);
  return Array.from(counts, ([type, count]) => ({ type, count }));
}

export interface StatusPillInfo {
  text: string;
  variant: "success" | "warning" | "error" | "info";
}

export interface ParticipantVisualState {
  isSource: boolean;
  isDest: boolean;
  debitFailed: boolean;
  statusPills: StatusPillInfo[];
  edgeLabel: string | undefined;
  strokeColor: string;
}

export function computeParticipantVisualState(
  institutionId: string,
  activeTransfer: TransferResponse | null,
  isDark: boolean,
): ParticipantVisualState {
  const isSource = activeTransfer?.from.institutionId === institutionId;
  const isDest = activeTransfer?.to.institutionId === institutionId;
  const isSelfTransfer = isSource && isDest;

  // Supports both Demo uppercase and Live lowercase stage names
  const stage = activeTransfer?.currentStage;
  const isDebitStage = stage === "DEBIT_LEG" || stage === "debit_source";
  const isResolutionStage =
    stage === "RESOLUTION" || stage === "resolve" || stage === "resolve_credit";
  const isReversalStage = stage === "resolve_reversal";
  const debitFailed = Boolean(
    activeTransfer &&
      (activeTransfer.state === "UNKNOWN" || activeTransfer.state === "REJECTED") &&
      (isDebitStage ||
        (isResolutionStage && activeTransfer.emittedBy !== "DESTINATION")),
  );

  const statusPills: StatusPillInfo[] = [];

  if (activeTransfer) {
    if (isSource) {
      if (activeTransfer.state === "UNKNOWN" && (isDebitStage || isReversalStage)) {
        statusPills.push({
          text: isReversalStage ? "REVERSAL UNKNOWN" : "DEBIT TIMEOUT",
          variant: "warning",
        });
      } else if (
        activeTransfer.state === "REJECTED" &&
        (isDebitStage || (isResolutionStage && activeTransfer.emittedBy !== "DESTINATION"))
      ) {
        statusPills.push({ text: "DEBIT REJECTED", variant: "error" });
      } else if (activeTransfer.state === "REJECTED" && isReversalStage) {
        statusPills.push({ text: "DEBIT REVERSED", variant: "info" });
      } else {
        statusPills.push({ text: "DEBIT OK", variant: "success" });
      }
    }

    if (isDest && !debitFailed) {
      if (isResolutionStage && activeTransfer.state === "COMPLETED") {
        statusPills.push({ text: "RESOLVED", variant: "success" });
      } else if (activeTransfer.state === "UNKNOWN" && !isReversalStage) {
        statusPills.push({ text: "CREDIT TIMEOUT", variant: "warning" });
      } else if (activeTransfer.state === "COMPLETED") {
        statusPills.push({ text: "CREDIT OK", variant: "success" });
      } else if (activeTransfer.state === "REJECTED") {
        statusPills.push({ text: "CREDIT REJECTED", variant: "error" });
      } else if (
        activeTransfer.state === "IN_PROGRESS" ||
        activeTransfer.state === "ACCEPTED"
      ) {
        statusPills.push({ text: "IN PROGRESS", variant: "info" });
      }
    }
  }

  let edgeLabel: string | undefined;
  if (isSelfTransfer) {
    edgeLabel = debitFailed ? "DEBIT" : "DEBIT / CREDIT";
  } else if (isSource) {
    edgeLabel = "DEBIT";
  } else if (isDest && !debitFailed) {
    edgeLabel = "CREDIT";
  }

  const strokeColor =
    isSource && activeTransfer?.state === "UNKNOWN" && (isDebitStage || isReversalStage)
      ? "#f59e0b"
      : isSource && activeTransfer?.state === "REJECTED" && debitFailed
        ? "#f43f5e"
        : isDest && !debitFailed && activeTransfer?.state === "UNKNOWN"
          ? "#f59e0b"
          : isDest && !debitFailed && activeTransfer?.state === "REJECTED"
            ? "#f43f5e"
            : isSource || (isDest && !debitFailed)
              ? "#10b981"
              : isDark
                ? "#2e423b"
                : "#b6bfb4";

  return {
    isSource,
    isDest,
    debitFailed,
    statusPills,
    edgeLabel,
    strokeColor,
  };
}
