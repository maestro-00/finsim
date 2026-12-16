package io.github.mhnuk2007.finsim.simulation;

import io.github.mhnuk2007.finsim.core.ApiErrorCode;

/** Exceptions exposed by the {@code finsim.simulation} module API. */
public final class SimulationExceptions {

  private SimulationExceptions() {}

  public abstract static class SimulationException extends RuntimeException {
    private final String code;

    protected SimulationException(ApiErrorCode code, String message) {
      super(message);
      this.code = code.code();
    }

    public String code() {
      return code;
    }
  }

  public static class SimulationControlDisabledException extends SimulationException {
    public SimulationControlDisabledException(String message) {
      super(ApiErrorCode.SIMULATION_CONTROL_DISABLED, message);
    }
  }

  public static class InvalidSimulationRequestException extends SimulationException {
    public InvalidSimulationRequestException(String message) {
      super(ApiErrorCode.INVALID_REQUEST, message);
    }
  }

  public static class SnapshotReconciliationRequiredException extends SimulationException {
    public SnapshotReconciliationRequiredException(String message) {
      super(ApiErrorCode.RECONCILIATION_REQUIRED, message);
    }
  }
}
