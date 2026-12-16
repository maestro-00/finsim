package io.github.mhnuk2007.finsim.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.mhnuk2007.finsim.sim.SnapshotParticipant;

/** A module-owned snapshot whose rows are restored in the lifecycle transaction. */
public interface SimulationSnapshotExtension extends SnapshotParticipant<JsonNode> {
  boolean ownsClockEvent(String eventName);

  void restoreRows(String runId, JsonNode state);

  /** Reconnects module timers after the clock is restored and before the new run opens. */
  void activateRestored(String runId, JsonNode state);
}
