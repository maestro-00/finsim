import type { ApiClientError } from "./client";

export interface ReadOnlyGuardState {
  locked: boolean;
  tokenRejected: boolean;
  status?: number;
  code?: string;
  message?: string;
  path?: string;
}

export const INITIAL_READ_ONLY_GUARD_STATE: ReadOnlyGuardState = {
  locked: false,
  tokenRejected: false,
};

export interface ApiAuthEvent {
  type: "guard_rejected" | "mutation_succeeded";
  status?: number;
  code?: string;
  message?: string;
  path?: string;
  hasToken: boolean;
}

type ApiAuthListener = (event: ApiAuthEvent) => void;

const listeners = new Set<ApiAuthListener>();

export function subscribeApiAuthEvents(listener: ApiAuthListener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function emitApiAuthEvent(event: ApiAuthEvent): void {
  for (const listener of listeners) {
    listener(event);
  }
}

export function isOperatorGuardStatus(status: number, code?: string): boolean {
  if (status === 401) {
    return true;
  }
  if (status === 403) {
    return code !== "SIMULATION_CONTROL_DISABLED";
  }
  return false;
}

export function isOperatorGuardError(err: unknown): err is ApiClientError {
  if (!err || typeof err !== "object") {
    return false;
  }
  const maybe = err as { status?: unknown; code?: unknown };
  return (
    typeof maybe.status === "number" &&
    isOperatorGuardStatus(maybe.status, typeof maybe.code === "string" ? maybe.code : undefined)
  );
}

export function reduceReadOnlyGuardState(
  _state: ReadOnlyGuardState,
  event: ApiAuthEvent,
): ReadOnlyGuardState {
  if (event.type === "guard_rejected") {
    return {
      locked: true,
      tokenRejected: event.hasToken,
      status: event.status,
      code: event.code,
      message: event.message,
      path: event.path,
    };
  }
  return INITIAL_READ_ONLY_GUARD_STATE;
}

export function formatMutationError(
  err: unknown,
  fallback: string,
  hasToken = false,
): string {
  if (isOperatorGuardError(err)) {
    const prefix = `${err.status} ${err.code}`;
    if (hasToken) {
      return `${prefix}: Operator token was rejected or insufficient for this action. Update or clear your Operator Token in Live API settings.`;
    }
    return `Read-Only Mode (${prefix}): Hosted prod guard blocked this mutation. Open Live API settings and enter an Operator Token to unlock admin actions.`;
  }
  if (err && typeof err === "object" && "status" in err && "code" in err && "message" in err) {
    const apiErr = err as { status: unknown; code: unknown; message: unknown };
    if (
      typeof apiErr.status === "number" &&
      typeof apiErr.code === "string" &&
      typeof apiErr.message === "string"
    ) {
      return `${apiErr.status} ${apiErr.code}: ${apiErr.message}`;
    }
  }
  if (err instanceof Error && err.message) {
    return err.message;
  }
  return fallback;
}
