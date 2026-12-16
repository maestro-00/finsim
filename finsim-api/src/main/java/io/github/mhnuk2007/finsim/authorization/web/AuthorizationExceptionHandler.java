package io.github.mhnuk2007.finsim.authorization.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.mhnuk2007.finsim.authorization.AuthorizationException;
import io.github.mhnuk2007.finsim.core.ApiErrorCode;
import io.github.mhnuk2007.finsim.sim.SimulationLifecycleExceptions.SimulationBusyException;
import io.github.mhnuk2007.finsim.sim.SimulationLifecycleExceptions.SimulationRestoreFailedException;
import java.time.DateTimeException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = AuthorizationController.class)
public class AuthorizationExceptionHandler {
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record ErrorResponse(String code, String message, String transferId) {}

  @ExceptionHandler(AuthorizationException.class)
  public ResponseEntity<ErrorResponse> authorizationError(AuthorizationException ex) {
    return ResponseEntity.status(ex.status())
        .body(new ErrorResponse(ex.code(), ex.getMessage(), ex.transferId()));
  }

  @ExceptionHandler({
    IllegalArgumentException.class,
    DateTimeException.class,
    ArithmeticException.class
  })
  public ResponseEntity<ErrorResponse> validationError(RuntimeException ex) {
    return ResponseEntity.badRequest()
        .body(new ErrorResponse(ApiErrorCode.INVALID_REQUEST.code(), ex.getMessage(), null));
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ErrorResponse> invalidJson() {
    return ResponseEntity.badRequest()
        .body(
            new ErrorResponse(ApiErrorCode.INVALID_REQUEST.code(), "Malformed request body", null));
  }

  @ExceptionHandler(SimulationBusyException.class)
  public ResponseEntity<ErrorResponse> busy(SimulationBusyException ex) {
    return ResponseEntity.status(409)
        .body(new ErrorResponse(ApiErrorCode.SIMULATION_BUSY.code(), ex.getMessage(), null));
  }

  @ExceptionHandler(SimulationRestoreFailedException.class)
  public ResponseEntity<ErrorResponse> restoreFailed(SimulationRestoreFailedException ex) {
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
        .body(
            new ErrorResponse(
                ApiErrorCode.SIMULATION_RESTORE_FAILED.code(), ex.getMessage(), null));
  }
}
