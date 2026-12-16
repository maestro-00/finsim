package io.github.mhnuk2007.finsim.authorization;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.mhnuk2007.finsim.core.AuthorizationState;
import io.github.mhnuk2007.finsim.transfer.TransferDtos.AccountRefDto;
import io.github.mhnuk2007.finsim.transfer.TransferDtos.MoneyDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

public final class AuthorizationDtos {
  private AuthorizationDtos() {}

  public record AuthorizeRequest(
      String networkId,
      AccountRefDto from,
      AccountRefDto to,
      MoneyDto money,
      String ttl,
      Instant expiresAt) {}

  public record CaptureRequest(String amount, boolean finalCapture) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  @Schema(
      name = "Authorization",
      requiredProperties = {
        "authorizationId",
        "networkId",
        "from",
        "to",
        "currency",
        "state",
        "authorizedAmount",
        "capturedAmount",
        "voidedAmount",
        "remainingHold",
        "expiresAt",
        "captureTransferIds",
        "provenance"
      })
  public record AuthorizationResponse(
      String authorizationId,
      String networkId,
      AccountRefDto from,
      AccountRefDto to,
      String currency,
      AuthorizationState state,
      String authorizedAmount,
      String capturedAmount,
      String voidedAmount,
      String remainingHold,
      Instant expiresAt,
      List<String> captureTransferIds,
      String provenance,
      String captureTransferId,
      String captureTransferState) {}

  public record AuthorizeResult(AuthorizationResponse authorization, boolean replay) {}
}
