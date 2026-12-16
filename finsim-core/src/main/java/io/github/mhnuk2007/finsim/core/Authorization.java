package io.github.mhnuk2007.finsim.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

/** A platform-managed reservation with exact monetary conservation. */
public record Authorization(
    String id,
    String networkId,
    AccountRef from,
    AccountRef to,
    Money money,
    BigDecimal capturedAmount,
    BigDecimal voidedAmount,
    AuthorizationState state,
    Instant expiresAt) {

  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(8);

  public Authorization {
    Objects.requireNonNull(id);
    Objects.requireNonNull(networkId);
    Objects.requireNonNull(from);
    Objects.requireNonNull(to);
    Objects.requireNonNull(state);
    Objects.requireNonNull(expiresAt);
    money = new Money(normalize(money.amount()), money.currency());
    capturedAmount = normalize(capturedAmount);
    voidedAmount = normalize(voidedAmount);
    BigDecimal remaining = money.amount().subtract(capturedAmount).subtract(voidedAmount);
    if (money.amount().signum() <= 0
        || capturedAmount.signum() < 0
        || voidedAmount.signum() < 0
        || remaining.signum() < 0
        || state.isOpen() != (remaining.signum() > 0)
        || (state.isOpen() && voidedAmount.signum() != 0)
        || (state == AuthorizationState.AUTHORIZED && capturedAmount.signum() != 0)
        || (state == AuthorizationState.PARTIALLY_CAPTURED && capturedAmount.signum() == 0)
        || (state == AuthorizationState.CAPTURED && capturedAmount.signum() == 0)
        || ((state == AuthorizationState.VOIDED || state == AuthorizationState.EXPIRED)
            && voidedAmount.signum() == 0)) {
      throw new IllegalArgumentException("Invalid authorization amounts for " + state);
    }
  }

  public static Authorization open(
      String id, String networkId, AccountRef from, AccountRef to, Money money, Instant expiresAt) {
    return new Authorization(
        id, networkId, from, to, money, ZERO, ZERO, AuthorizationState.AUTHORIZED, expiresAt);
  }

  public BigDecimal remainingHold() {
    return money.amount().subtract(capturedAmount).subtract(voidedAmount);
  }

  public Authorization capture(BigDecimal amount, boolean finalCapture) {
    requireOpen();
    amount = normalize(amount);
    if (amount.signum() <= 0 || amount.compareTo(remainingHold()) > 0) {
      throw new IllegalArgumentException("Capture must be positive and within the remaining hold");
    }
    BigDecimal remainder = remainingHold().subtract(amount);
    boolean closed = finalCapture || remainder.signum() == 0;
    return new Authorization(
        id,
        networkId,
        from,
        to,
        money,
        capturedAmount.add(amount),
        closed ? remainder : ZERO,
        closed ? AuthorizationState.CAPTURED : AuthorizationState.PARTIALLY_CAPTURED,
        expiresAt);
  }

  public Authorization release(AuthorizationState terminalState) {
    requireOpen();
    if (terminalState != AuthorizationState.VOIDED && terminalState != AuthorizationState.EXPIRED) {
      throw new IllegalArgumentException("Release requires VOIDED or EXPIRED");
    }
    return new Authorization(
        id, networkId, from, to, money, capturedAmount, remainingHold(), terminalState, expiresAt);
  }

  private void requireOpen() {
    if (!state.isOpen()) {
      throw new IllegalStateException("Authorization is already " + state);
    }
  }

  private static BigDecimal normalize(BigDecimal amount) {
    BigDecimal normalized = amount.setScale(8, RoundingMode.UNNECESSARY);
    if (normalized.precision() > 22) {
      throw new IllegalArgumentException("Authorization amount exceeds NUMERIC(22,8)");
    }
    return normalized;
  }
}
