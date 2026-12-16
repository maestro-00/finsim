package io.github.mhnuk2007.finsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jayway.jsonpath.JsonPath;
import io.github.mhnuk2007.finsim.authorization.AuthorizationDtos.AuthorizationResponse;
import io.github.mhnuk2007.finsim.authorization.AuthorizationDtos.AuthorizeRequest;
import io.github.mhnuk2007.finsim.authorization.AuthorizationDtos.CaptureRequest;
import io.github.mhnuk2007.finsim.authorization.AuthorizationException;
import io.github.mhnuk2007.finsim.authorization.AuthorizationService;
import io.github.mhnuk2007.finsim.core.AccountRef;
import io.github.mhnuk2007.finsim.core.AuthorizationState;
import io.github.mhnuk2007.finsim.core.JournalEntryType;
import io.github.mhnuk2007.finsim.core.TransferState;
import io.github.mhnuk2007.finsim.ledger.LedgerDtos.AccountBalanceView;
import io.github.mhnuk2007.finsim.ledger.LedgerDtos.JournalEntryView;
import io.github.mhnuk2007.finsim.ledger.LedgerService;
import io.github.mhnuk2007.finsim.sim.VirtualClock;
import io.github.mhnuk2007.finsim.simulation.SimulationDtos.AdvanceClockRequest;
import io.github.mhnuk2007.finsim.simulation.SimulationExceptions.SnapshotReconciliationRequiredException;
import io.github.mhnuk2007.finsim.simulation.SimulationLifecycleService;
import io.github.mhnuk2007.finsim.simulation.VirtualClockService;
import io.github.mhnuk2007.finsim.transfer.TransferDtos.AccountRefDto;
import io.github.mhnuk2007.finsim.transfer.TransferDtos.MoneyDto;
import io.github.mhnuk2007.finsim.transfer.TransferService;
import io.github.mhnuk2007.finsim.transfer.internal.ParticipantClient;
import io.github.mhnuk2007.finsim.transfer.internal.ParticipantClient.LegResponsePayload;
import io.github.mhnuk2007.finsim.transfer.internal.ParticipantClient.PaymentCallOutcome;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AuthorizationLifecycleIntegrationTests {
  private static final AccountRef CARDHOLDER = AccountRef.of("bank-a", "ACC-1");
  private static final String AUTHORIZATIONS = "/api/v1/authorizations";

  @Autowired AuthorizationService authorizations;
  @Autowired SimulationLifecycleService lifecycle;
  @Autowired VirtualClockService clock;
  @Autowired VirtualClock virtualClock;
  @Autowired TransferService transfers;
  @MockitoSpyBean LedgerService ledger;
  @MockitoBean ParticipantClient participant;

  @Value("${local.server.port}")
  int port;

  private final HttpClient http = HttpClient.newHttpClient();

  @BeforeEach
  void reset() {
    lifecycle.resetToBaseline();
    when(participant.applyLeg(anyString(), anyString(), any()))
        .thenAnswer(call -> PaymentCallOutcome.completed(call.getArgument(1)));
  }

  @Test
  void httpLifecycleReplaysOriginalResponsesAndPostsOneEntryPerCapture() throws Exception {
    String request =
        """
        {"networkId":"sandbox","from":{"institutionId":"bank-a","accountReference":"ACC-1"},
         "to":{"institutionId":"bank-b","accountReference":"ACC-2"},
         "money":{"amount":"200","currency":"USD"}}
        """;
    var created = post(AUTHORIZATIONS, "authorize-001", request);
    assertThat(created.statusCode()).isEqualTo(201);
    String id = JsonPath.read(created.body(), "$.authorizationId");
    assertThat(created.headers().firstValue("Location")).contains(AUTHORIZATIONS + "/" + id);
    var capture =
        post(
            AUTHORIZATIONS + "/" + id + "/capture",
            "capture-001",
            """
        {"amount":"80"}
        """);
    assertThat(capture.statusCode()).isEqualTo(200);
    String transferId = JsonPath.read(capture.body(), "$.captureTransferId");
    assertThat(authorizations.get(id).state()).isEqualTo(AuthorizationState.PARTIALLY_CAPTURED);
    assertThat(balance().reservedBalance()).isEqualByComparingTo("120");
    assertThat(post(AUTHORIZATIONS, "authorize-001", request).body()).isEqualTo(created.body());
    assertThat(
            post(
                    AUTHORIZATIONS + "/" + id + "/capture",
                    "capture-001",
                    """
        {"amount":"80.00"}
        """)
                .body())
        .isEqualTo(capture.body());
    assertThat(post(AUTHORIZATIONS + "/" + id + "/void", "capture-001", "").statusCode())
        .isEqualTo(409);
    assertThat(
            post(
                    AUTHORIZATIONS + "/" + id + "/capture",
                    "over-capture",
                    """
        {"amount":"121"}
        """)
                .statusCode())
        .isEqualTo(422);

    var finalCapture = authorizations.capture(id, "capture-002", new CaptureRequest("20", true));
    assertThat(finalCapture.state()).isEqualTo(AuthorizationState.CAPTURED);
    assertThat(finalCapture.voidedAmount()).isEqualTo("100.00000000");
    assertThat(finalCapture.captureTransferIds())
        .containsExactly(transferId, finalCapture.captureTransferId());
    assertThat(balance().reservedBalance()).isZero();
    assertThat(balance().settledBalance()).isEqualByComparingTo("900");
    assertHoldCapture(runId(), transferId);
    assertHoldCapture(runId(), finalCapture.captureTransferId());
    assertThat(ledger.auditRunBalances(runId()).discrepancies()).isEmpty();
    verify(participant, times(4)).applyLeg(anyString(), anyString(), any());
  }

  @Test
  void clockAdvanceDuringCaptureDefersExpiryUntilResolution() throws Exception {
    String id = authorize("PT2H");
    CountDownLatch debitEntered = new CountDownLatch(1);
    CountDownLatch continueDebit = new CountDownLatch(1);
    when(participant.applyLeg(anyString(), anyString(), any()))
        .thenAnswer(
            call -> {
              if (call.getArgument(1, String.class).endsWith("-debit")) {
                debitEntered.countDown();
                assertThat(continueDebit.await(15, TimeUnit.SECONDS)).isTrue();
                return PaymentCallOutcome.completed("debit");
              }
              return PaymentCallOutcome.timedOut("Credit response lost after processing");
            });

    try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
      var inFlight =
          threads.submit(
              () -> authorizations.capture(id, "capture-001", new CaptureRequest("80", false)));
      try {
        assertThat(debitEntered.await(15, TimeUnit.SECONDS)).isTrue();
        var advance = threads.submit(() -> clock.advance(new AdvanceClockRequest("PT2H", null)));
        advance.get(10, TimeUnit.SECONDS);
        assertThat(balance().reservedBalance()).isEqualByComparingTo("200");
        assertThatThrownBy(() -> authorizations.voidAuthorization(id, "void-pending"))
            .isInstanceOfSatisfying(
                AuthorizationException.class,
                ex -> assertThat(ex.code()).isEqualTo("RECONCILIATION_REQUIRED"));
      } finally {
        continueDebit.countDown();
      }
      AuthorizationResponse submitted = inFlight.get(15, TimeUnit.SECONDS);
      assertThat(submitted.captureTransferState()).isEqualTo("UNKNOWN");
      assertThat(ledger.listEntriesForTransaction(runId(), submitted.captureTransferId()))
          .isEmpty();
      assertThatThrownBy(() -> lifecycle.captureSnapshot("unknown capture", null))
          .isInstanceOf(SnapshotReconciliationRequiredException.class);

      when(participant.queryLegStatus(anyString(), anyString(), anyString()))
          .thenAnswer(
              call ->
                  Optional.of(
                      new LegResponsePayload(
                          call.getArgument(1),
                          call.getArgument(2),
                          "COMPLETED",
                          null,
                          "applied",
                          "SYNTHETIC")));
      assertThat(transfers.resolveTransfer(submitted.captureTransferId()).getState())
          .isEqualTo(TransferState.COMPLETED);
      assertThat(transfers.resolveTransfer(submitted.captureTransferId()).getState())
          .isEqualTo(TransferState.COMPLETED);
      assertThat(authorizations.get(id).state()).isEqualTo(AuthorizationState.EXPIRED);
      assertThat(authorizations.get(id).voidedAmount()).isEqualTo("120.00000000");
      assertThat(balance().reservedBalance()).isZero();
      assertHoldCapture(runId(), submitted.captureTransferId());
      verify(participant, times(2)).applyLeg(anyString(), anyString(), any());
    }
  }

  @Test
  void lazyExpiryCommitsTheReleaseBeforeRejectingAWrite() {
    String id = authorize("PT2H");
    // Simulate a missing timer without changing the active database run.
    virtualClock.reset(virtualClock.now().plusSeconds(7200));

    assertThatThrownBy(() -> authorizations.voidAuthorization(id, "void-expired"))
        .isInstanceOfSatisfying(
            AuthorizationException.class,
            ex -> assertThat(ex.code()).isEqualTo("AUTHORIZATION_EXPIRED"));
    assertThat(authorizations.get(id).state()).isEqualTo(AuthorizationState.EXPIRED);
    assertThat(balance().reservedBalance()).isZero();
    assertThat(balance().settledBalance()).isEqualByComparingTo("1000");
  }

  @Test
  void rejectedCreditReversesTheParticipantDebitAndPreservesTheHold() {
    String id = authorize("PT2H");
    when(participant.applyLeg(anyString(), anyString(), any()))
        .thenAnswer(
            call -> {
              String key = call.getArgument(1);
              return key.endsWith("-credit")
                  ? PaymentCallOutcome.rejected("AC01", "Merchant rejected credit")
                  : PaymentCallOutcome.completed(key);
            });

    var rejected = authorizations.capture(id, "capture-001", new CaptureRequest("100", false));
    assertThat(rejected.captureTransferState()).isEqualTo("REJECTED");
    assertThat(authorizations.get(id).state()).isEqualTo(AuthorizationState.AUTHORIZED);
    assertThat(ledger.listEntriesForTransaction(runId(), rejected.captureTransferId())).isEmpty();
    assertThat(balance().reservedBalance()).isEqualByComparingTo("200");
    assertThat(balance().settledBalance()).isEqualByComparingTo("1000");
    verify(participant, times(3)).applyLeg(anyString(), anyString(), any());
  }

  @Test
  void failedLocalFinalizationRetriesUsingTheSameParticipantKeys() {
    String id = authorize("PT2H");
    Set<String> applied = ConcurrentHashMap.newKeySet();
    when(participant.applyLeg(anyString(), anyString(), any()))
        .thenAnswer(
            call -> {
              String key = call.getArgument(1);
              applied.add(key);
              return PaymentCallOutcome.completed(key);
            });
    AtomicBoolean first = new AtomicBoolean(true);
    doAnswer(
            call -> {
              if (first.getAndSet(false)) {
                throw new IllegalStateException("Synthetic failure after settlement");
              }
              return call.callRealMethod();
            })
        .when(ledger)
        .captureHold(
            anyString(), any(), any(), any(), any(), anyString(), anyString(), any(), anyString());

    assertThatThrownBy(() -> authorizations.capture(id, "capture-001", null))
        .hasMessage("Synthetic failure after settlement");
    assertThat(balance().reservedBalance()).isEqualByComparingTo("200");
    AuthorizationResponse retried = authorizations.capture(id, "capture-001", null);
    assertThat(retried.state()).isEqualTo(AuthorizationState.CAPTURED);
    assertThat(applied)
        .containsExactlyInAnyOrder(
            retried.captureTransferId() + "-debit", retried.captureTransferId() + "-credit");
    assertHoldCapture(runId(), retried.captureTransferId());
    assertThat(ledger.auditRunBalances(runId()).discrepancies()).isEmpty();
  }

  @Test
  void snapshotReplayRestoresOneExpiryAndLeavesBothRunsAuditable() {
    String id = authorize("PT2H");
    AuthorizationResponse partiallyCaptured =
        authorizations.capture(id, "capture-001", new CaptureRequest("60", false));
    String snapshotId = lifecycle.captureSnapshot("partially captured", null).snapshotId();
    String originalRun = runId();

    assertThat(authorizations.voidAuthorization(id, "void-001").state())
        .isEqualTo(AuthorizationState.VOIDED);
    assertThat(balance().reservedBalance()).isZero();
    lifecycle.resetToBaseline();
    assertThatThrownBy(() -> authorizations.get(id)).isInstanceOf(AuthorizationException.class);

    for (int replay = 0; replay < 2; replay++) {
      lifecycle.restoreSnapshot(snapshotId);
      assertThat(runId()).isNotEqualTo(originalRun);
      assertThat(virtualClock.pendingEventCount()).isEqualTo(1);
      assertThat(authorizations.get(id).captureTransferIds())
          .isEqualTo(partiallyCaptured.captureTransferIds());
      assertThat(balance().reservedBalance()).isEqualByComparingTo("140");
      clock.advance(new AdvanceClockRequest("PT2H", null));
      assertThat(authorizations.get(id).state()).isEqualTo(AuthorizationState.EXPIRED);
      assertThat(authorizations.get(id).voidedAmount()).isEqualTo("140.00000000");
      assertThat(balance().reservedBalance()).isZero();
      assertThat(ledger.auditRunBalances(runId()).discrepancies()).isEmpty();
      assertThatThrownBy(() -> authorizations.capture(id, "capture-002", null))
          .isInstanceOfSatisfying(
              AuthorizationException.class,
              ex -> assertThat(ex.code()).isEqualTo("AUTHORIZATION_EXPIRED"));
    }
    assertHoldCapture(originalRun, partiallyCaptured.captureTransferId());
  }

  private HttpResponse<String> post(String path, String key, String body) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .header("Idempotency-Key", key)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private String authorize(String ttl) {
    return authorizations
        .authorize(
            "authorize-001",
            new AuthorizeRequest(
                "sandbox",
                new AccountRefDto("bank-a", "ACC-1"),
                new AccountRefDto("bank-b", "ACC-2"),
                new MoneyDto("200", "USD"),
                ttl,
                null))
        .authorization()
        .authorizationId();
  }

  private String runId() {
    return lifecycle.status().activeRunId();
  }

  private AccountBalanceView balance() {
    return ledger.findAccountBalance(runId(), CARDHOLDER, "USD").orElseThrow();
  }

  private void assertHoldCapture(String runId, String transferId) {
    List<JournalEntryView> entries = ledger.listEntriesForTransaction(runId, transferId);
    assertThat(entries)
        .extracting(JournalEntryView::entryType)
        .containsExactly(JournalEntryType.HOLD_CAPTURE);
    assertThat(entries.getFirst().postings()).hasSize(2);
  }
}
