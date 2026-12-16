package io.github.mhnuk2007.finsim.transfer;

import io.github.mhnuk2007.finsim.core.Transfer;
import io.github.mhnuk2007.finsim.transfer.TransferDtos.CreateTransferRequest;
import io.github.mhnuk2007.finsim.transfer.internal.TransferOrchestrator;
import io.github.mhnuk2007.finsim.transfer.internal.TransferRepository;
import io.github.mhnuk2007.finsim.transfer.internal.TransferStageRepository;
import io.github.mhnuk2007.finsim.transfer.internal.TransferTraceRecorder;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Runs the regular participant workflow with local settlement delegated to the hold owner. */
@Component
public class AuthorizationCaptureTransfers {

  private final TransferRepository transfers;
  private final TransferStageRepository stages;
  private final TransferOrchestrator orchestrator;
  private final TransferTraceRecorder trace;

  public AuthorizationCaptureTransfers(
      TransferRepository transfers,
      TransferStageRepository stages,
      TransferOrchestrator orchestrator,
      TransferTraceRecorder trace) {
    this.transfers = transfers;
    this.stages = stages;
    this.orchestrator = orchestrator;
    this.trace = trace;
  }

  public Transfer settle(
      String id, String networkId, CreateTransferRequest request, Instant virtualAt) {
    return trace.atVirtualTime(
        virtualAt,
        () ->
            transfers
                .findById(id)
                .map(
                    entity ->
                        orchestrator.resolve(
                            entity.toDomain(stages.findByTransferIdOrderByIdAsc(id))))
                .orElseGet(() -> orchestrator.orchestrate(id, networkId, id, request, true)));
  }
}
