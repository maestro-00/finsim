package io.github.mhnuk2007.finsim.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

class AuthorizationTest {
  @Test
  void finalCaptureReleasesTheRemainderAndClosesTheHold() {
    Authorization captured = open("200").capture(new BigDecimal("80.12345678"), true);
    assertThat(captured.state()).isEqualTo(AuthorizationState.CAPTURED);
    assertThat(captured.capturedAmount()).isEqualByComparingTo("80.12345678");
    assertThat(captured.voidedAmount()).isEqualByComparingTo("119.87654322");
    assertThat(captured.remainingHold()).isZero();
    assertThatThrownBy(() -> captured.capture(BigDecimal.ONE, false))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void rejectsOverCaptureAndReleaseFromTerminalStates() {
    Authorization open = open("200");
    assertThatThrownBy(() -> open.capture(new BigDecimal("200.00000001"), false))
        .isInstanceOf(IllegalArgumentException.class);
    Authorization voided = open.release(AuthorizationState.VOIDED);
    assertThatThrownBy(() -> voided.release(AuthorizationState.EXPIRED))
        .isInstanceOf(IllegalStateException.class);
  }

  @Property
  void arbitraryPartialCapturesAndReleasesConserveExactly(
      @ForAll @Size(max = 50) List<@IntRange(min = 1, max = 100_000_000) Integer> amounts,
      @ForAll boolean expire) {
    Authorization authorization = open("1.00000000");
    for (int raw : amounts) {
      if (!authorization.state().isOpen()) {
        break;
      }
      BigDecimal amount = BigDecimal.valueOf(raw, 8).min(authorization.remainingHold());
      authorization = authorization.capture(amount, false);
      assertThat(authorization.capturedAmount().add(authorization.remainingHold()))
          .isEqualByComparingTo("1.00000000");
    }
    if (authorization.state().isOpen()) {
      authorization =
          authorization.release(expire ? AuthorizationState.EXPIRED : AuthorizationState.VOIDED);
    }
    assertThat(authorization.remainingHold()).isZero();
    assertThat(authorization.capturedAmount().add(authorization.voidedAmount()))
        .isEqualByComparingTo("1.00000000");
  }

  private static Authorization open(String amount) {
    return Authorization.open(
        "auth",
        "sandbox",
        AccountRef.of("bank-a", "ACC-1"),
        AccountRef.of("bank-b", "ACC-2"),
        Money.of(amount, "USD"),
        Instant.EPOCH.plusSeconds(10));
  }
}
