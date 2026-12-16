package io.github.mhnuk2007.finsim.authorization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.github.mhnuk2007.finsim.authorization.internal.AuthorizationRepository;
import io.github.mhnuk2007.finsim.authorization.internal.AuthorizationRepository.Capture;
import io.github.mhnuk2007.finsim.core.Authorization;
import io.github.mhnuk2007.finsim.sim.SimulationLifecycleExceptions.SnapshotIntegrityException;
import io.github.mhnuk2007.finsim.sim.SimulationResetContext;
import io.github.mhnuk2007.finsim.simulation.SimulationExceptions.SnapshotReconciliationRequiredException;
import io.github.mhnuk2007.finsim.simulation.SimulationRunContext;
import io.github.mhnuk2007.finsim.simulation.SimulationSnapshotExtension;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class AuthorizationSnapshotParticipant implements SimulationSnapshotExtension {
  record HeldAuthorization(Authorization authorization, List<Capture> captures) {}

  private enum Transition implements Prepared {
    RESET,
    RESTORE
  }

  private final AuthorizationRepository repository;
  private final ObjectProvider<SimulationRunContext> context;
  private final ObjectProvider<AuthorizationService> service;
  private final Clock wallClock;
  private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();

  public AuthorizationSnapshotParticipant(
      AuthorizationRepository repository,
      ObjectProvider<SimulationRunContext> context,
      ObjectProvider<AuthorizationService> service,
      Clock wallClock) {
    this.repository = repository;
    this.context = context;
    this.service = service;
    this.wallClock = wallClock;
  }

  @Override
  public String id() {
    return "authorization-holds";
  }

  @Override
  public int stateVersion() {
    return 1;
  }

  @Override
  public JsonNode capture() {
    String runId = SimulationRunContext.resolveRunId(context.getIfAvailable());
    if (repository.hasUnsettled(runId)) {
      throw new SnapshotReconciliationRequiredException(
          "Resolve unsettled authorization captures before creating a snapshot");
    }
    return mapper.valueToTree(
        repository.open(runId).stream()
            .map(auth -> new HeldAuthorization(auth, repository.settled(runId, auth.id())))
            .toList());
  }

  @Override
  public Prepared prepareRestore(JsonNode state) {
    for (HeldAuthorization held : decode(state)) {
      if (!held.authorization().state().isOpen()) {
        throw new SnapshotIntegrityException("Authorization snapshot contains a closed hold");
      }
    }
    return Transition.RESTORE;
  }

  @Override
  public Prepared prepareReset(SimulationResetContext context) {
    return Transition.RESET;
  }

  @Override
  public void commit(Prepared prepared) {
    if (prepared == Transition.RESET) {
      service.getObject().clearExpiryHandles();
    }
  }

  @Override
  public void abort(Prepared prepared) {}

  @Override
  public boolean ownsClockEvent(String eventName) {
    return eventName.startsWith(AuthorizationService.EXPIRY_EVENT_PREFIX);
  }

  @Override
  public void restoreRows(String runId, JsonNode state) {
    for (HeldAuthorization held : decode(state)) {
      Authorization auth = held.authorization();
      repository.insert(runId, auth, wallClock.instant());
      for (Capture capture : held.captures()) {
        repository.insertCapture(
            new Capture(
                runId,
                auth.id(),
                capture.transferId(),
                null,
                capture.amount(),
                capture.finalCapture(),
                "COMPLETED",
                capture.createdAt()));
      }
    }
  }

  @Override
  public void activateRestored(String runId, JsonNode state) {
    AuthorizationService authorizations = service.getObject();
    authorizations.clearExpiryHandles();
    for (HeldAuthorization held : decode(state)) {
      Authorization auth = held.authorization();
      authorizations.schedule(runId, auth.id(), auth.expiresAt());
    }
  }

  private List<HeldAuthorization> decode(JsonNode state) {
    try {
      if (!state.isArray()) {
        throw new IllegalArgumentException("Expected an array");
      }
      return List.of(mapper.treeToValue(state, HeldAuthorization[].class));
    } catch (Exception ex) {
      throw new SnapshotIntegrityException("Invalid authorization hold state: " + ex.getMessage());
    }
  }
}
