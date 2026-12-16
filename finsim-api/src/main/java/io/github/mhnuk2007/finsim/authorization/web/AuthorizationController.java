package io.github.mhnuk2007.finsim.authorization.web;

import io.github.mhnuk2007.finsim.authorization.AuthorizationDtos.AuthorizationResponse;
import io.github.mhnuk2007.finsim.authorization.AuthorizationDtos.AuthorizeRequest;
import io.github.mhnuk2007.finsim.authorization.AuthorizationDtos.CaptureRequest;
import io.github.mhnuk2007.finsim.authorization.AuthorizationService;
import io.github.mhnuk2007.finsim.authorization.web.AuthorizationExceptionHandler.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/v1/authorizations", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuthorizationController {
  private final AuthorizationService service;

  public AuthorizationController(AuthorizationService service) {
    this.service = service;
  }

  @PostMapping
  @Operation(
      operationId = "createAuthorization",
      summary = "Reserve funds for a card authorization")
  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "Authorization created",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = AuthorizationResponse.class))),
    @ApiResponse(
        responseCode = "200",
        description = "Original authorization replayed",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = AuthorizationResponse.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request or idempotency key",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "409",
        description = "Key conflict or simulation busy",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description = "Insufficient available funds or invalid routing",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "500",
        description = "Simulation restore failed and reset is required (SIMULATION_RESTORE_FAILED)",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  public ResponseEntity<AuthorizationResponse> authorize(
      @Parameter(required = true, schema = @Schema(minLength = 8, maxLength = 128))
          @RequestHeader(value = "Idempotency-Key", required = false)
          String key,
      @RequestBody AuthorizeRequest request) {
    var result = service.authorize(key, request);
    if (result.replay()) {
      return ResponseEntity.ok(result.authorization());
    }
    return ResponseEntity.created(
            URI.create("/api/v1/authorizations/" + result.authorization().authorizationId()))
        .body(result.authorization());
  }

  @GetMapping("/{authorizationId}")
  @Operation(
      operationId = "getAuthorization",
      summary = "Read a card authorization in the active run")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Authorization and settled capture links",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = AuthorizationResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Authorization not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  public AuthorizationResponse get(@PathVariable String authorizationId) {
    return service.get(authorizationId);
  }

  @PostMapping("/{authorizationId}/capture")
  @Operation(operationId = "captureAuthorization", summary = "Capture all or part of the card hold")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Authorization and capture transfer outcome",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = AuthorizationResponse.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request or idempotency key",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Authorization not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "409",
        description = "Key conflict, terminal hold, pending capture, or simulation busy",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description = "Capture exceeds the remaining hold",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "500",
        description = "Simulation restore failed and reset is required (SIMULATION_RESTORE_FAILED)",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  public AuthorizationResponse capture(
      @PathVariable String authorizationId,
      @Parameter(required = true, schema = @Schema(minLength = 8, maxLength = 128))
          @RequestHeader(value = "Idempotency-Key", required = false)
          String key,
      @RequestBody(required = false) CaptureRequest request) {
    return service.capture(authorizationId, key, request);
  }

  @PostMapping("/{authorizationId}/void")
  @Operation(operationId = "voidAuthorization", summary = "Release the uncaptured card hold")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Authorization voided or original void replayed",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = AuthorizationResponse.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid idempotency key",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Authorization not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "409",
        description = "Key conflict, terminal hold, pending capture, or simulation busy",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "500",
        description = "Simulation restore failed and reset is required (SIMULATION_RESTORE_FAILED)",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  public AuthorizationResponse voidAuthorization(
      @PathVariable String authorizationId,
      @Parameter(required = true, schema = @Schema(minLength = 8, maxLength = 128))
          @RequestHeader(value = "Idempotency-Key", required = false)
          String key) {
    return service.voidAuthorization(authorizationId, key);
  }
}
