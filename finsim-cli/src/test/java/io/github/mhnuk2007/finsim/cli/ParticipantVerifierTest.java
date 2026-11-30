package io.github.mhnuk2007.finsim.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ParticipantVerifierTest {
  private HttpServer server;

  @AfterEach
  void stop() {
    if (server != null) server.stop(0);
  }

  @Test
  void conformingParticipantPassesWithoutDuplicateEffects() throws Exception {
    AtomicInteger effects = new AtomicInteger();
    Map<String, String> keys = new HashMap<>();
    Map<String, Map<String, Object>> legs = new HashMap<>();
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String method = exchange.getRequestMethod();
          int status = 200;
          Object body = Map.of("code", "INVALID_REQUEST", "message", "Unexpected request");
          if (path.endsWith("/health"))
            body = Map.of("status", "UP", "contractVersions", List.of("finsim/v1"));
          else if (path.endsWith("/capabilities"))
            body =
                Map.of(
                    "institutionType",
                    "BANK",
                    "capabilities",
                    List.of("ACCOUNT_DEBIT", "ACCOUNT_CREDIT", "STATUS_QUERY"),
                    "currencies",
                    List.of("USD"));
          else if ("PUT".equals(method)) {
            // Phase 8 probe: wrong HTTP method must yield 405
            status = 405;
            body = Map.of("code", "METHOD_NOT_ALLOWED", "message", "PUT is not supported");
          } else if (exchange.getRequestMethod().equals("POST")) {
            if (!"application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type"))) {
              status = 415;
              body = Map.of("code", "UNSUPPORTED_MEDIA_TYPE", "message", "JSON required");
            } else {
              String raw =
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
              @SuppressWarnings("unchecked")
              Map<String, Object> request = (Map<String, Object>) ContractJson.parse(raw);
              @SuppressWarnings("unchecked")
              Map<String, Object> money = (Map<String, Object>) request.get("money");
              // Phase 8 probe: numeric amount must yield 400
              if (request.containsKey("unexpected")) {
                status = 400;
                body = Map.of("code", "INVALID_REQUEST", "message", "unknown field");
              } else if (money != null && !(money.get("amount") instanceof String)) {
                status = 400;
                body = Map.of("code", "INVALID_AMOUNT", "message", "amount must be a string");
              } else {
                String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
                String id = (String) request.get("transactionId");
                String direction = (String) request.get("direction");
                String code = null;
                if (keys.containsKey(key)) {
                  if (!keys.get(key).equals(raw)) {
                    status = 409;
                    code = "IDEMPOTENCY_CONFLICT";
                  } else {
                    body = legs.get(id + direction);
                    status = ((Map<?, ?>) body).containsKey("code") ? 422 : 200;
                  }
                } else {
                  keys.put(key, raw);
                  if (money.get("currency").equals("XXX")) code = "AM03";
                  else if (money.get("amount").equals("0.00")) code = "AM02";
                  else if (request.get("accountReference").equals("ACC-UNKNOWN")) code = "AC01";
                  else if (request.get("accountReference").equals("ACC-CLOSED")) code = "AC04";
                  else if (money.get("amount").equals("999999999.00")) code = "AM04";
                  if (code == null) {
                    status = 201;
                    effects.incrementAndGet();
                    body =
                        Map.of(
                            "transactionId",
                            id,
                            "direction",
                            direction,
                            "status",
                            "COMPLETED",
                            "participantReference",
                            id,
                            "provenance",
                            "SYNTHETIC");
                    legs.put(id + direction, (Map<String, Object>) body);
                  } else {
                    status = 422;
                    body = Map.of("code", code, "message", "Rejected");
                    legs.put(
                        id + direction,
                        Map.of(
                            "transactionId",
                            id,
                            "direction",
                            direction,
                            "status",
                            "REJECTED",
                            "reasonCode",
                            code,
                            "provenance",
                            "SYNTHETIC"));
                  }
                }
                if (code != null && status == 409)
                  body = Map.of("code", code, "message", "Conflict");
              }
            }
          } else {
            String id = path.substring(path.lastIndexOf('/') + 1);
            String direction = exchange.getRequestURI().getQuery().substring(4);
            body = legs.get(id + direction);
            if (body == null) {
              status = 404;
              body = Map.of("code", "LEG_NOT_FOUND", "message", "Absent");
            }
          }
          byte[] bytes = ContractJson.write(body).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 5000, false)
            .run();
    assertThat(result.phases()).hasSize(8);
    assertThat(result.passed()).isTrue();
    assertThat(effects).hasValue(2);
    assertThat(ContractJson.parse(ParticipantVerifier.json(result))).isInstanceOf(Map.class);
  }

  @Test
  void badUrlAndMalformedJsonAreRejected() throws Exception {
    assertThat(ParticipantVerifier.validUrl("file:///tmp/bank")).isFalse();
    assertThat(ParticipantVerifier.validUrl("http://user:pass@localhost:9001")).isFalse();
    assertThat(ParticipantVerifier.validUrl("http://localhost:9001")).isTrue();
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> ContractJson.parse("{bad"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void brokenHealthProducesFailureAndContinuesOtherPhases() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          byte[] bytes = "{\"status\":\"DOWN\"}".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 5000, false)
            .run();
    assertThat(result.passed()).isFalse();
    assertThat(result.phases()).hasSize(8);
    assertThat(result.phases().get(0).details())
        .anySatisfy(s -> assertThat(s).contains("status=UP"));
  }

  @Test
  void verboseGetShowsEmptyRequestBody() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          byte[] bytes = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 5000, true)
            .run();
    assertThat(result.phases().get(0).details())
        .anySatisfy(s -> assertThat(s).contains(" request={} response=200 "));
  }

  @Test
  void unreachableParticipantReportsConnectionFailure() {
    var result = new ParticipantVerifier("http://localhost:1", 100, false).run();
    assertThat(result.passed()).isFalse();
    assertThat(result.phases()).hasSize(8);
    assertThat(result.phases().get(0).details())
        .anySatisfy(
            s -> assertThat(s).contains("GET http://localhost:1/finsim/v1/institution/health"));
  }

  @Test
  void slowParticipantReportsTimeout() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          try {
            Thread.sleep(250);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 20, false)
            .run();
    assertThat(result.passed()).isFalse();
    assertThat(result.phases().get(0).details())
        .anySatisfy(s -> assertThat(s.toLowerCase()).contains("timed out"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://localhost:8080/bank-a",
        "http://localhost:8080/sample-bank",
        "http://localhost:8080/bank/a/",
        "http://localhost:8080/api/v1/bank"
      })
  void shouldAcceptValidParticipantUrls(String url) {
    assertThat(ParticipantVerifier.validUrl(url)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://localhost:8080/./",
        "http://localhost:8080/../admin",
        "http://localhost:8080?query=1",
        "http://localhost:8080#fragment"
      })
  void shouldRejectInvalidParticipantUrls(String url) {
    assertThat(ParticipantVerifier.validUrl(url)).isFalse();
  }

  /** leg() must FAIL when a COMPLETED leg has "reasonCode": null in the response. */
  @Test
  void legFailsWhenReasonCodeIsNullOnCompletedLeg() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          int status = 200;
          Object body;
          if (path.endsWith("/health")) {
            body = Map.of("status", "UP", "contractVersions", List.of("finsim/v1"));
          } else if (path.endsWith("/capabilities")) {
            body =
                Map.of(
                    "institutionType", "BANK",
                    "capabilities", List.of("ACCOUNT_DEBIT", "ACCOUNT_CREDIT", "STATUS_QUERY"),
                    "currencies", List.of("USD"));
          } else if (exchange.getRequestMethod().equals("POST")) {
            String raw =
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            @SuppressWarnings("unchecked")
            Map<String, Object> req = (Map<String, Object>) ContractJson.parse(raw);
            String id = (String) req.get("transactionId");
            String direction = (String) req.get("direction");
            status = 201;
            // Intentionally serialize reasonCode: null on a COMPLETED leg – schema violation
            Map<String, Object> leg = new java.util.LinkedHashMap<>();
            leg.put("transactionId", id);
            leg.put("direction", direction);
            leg.put("status", "COMPLETED");
            leg.put("participantReference", id);
            leg.put("provenance", "SYNTHETIC");
            leg.put("reasonCode", null); // explicit null – violates OpenAPI type: string
            body = leg;
          } else {
            status = 405;
            body = Map.of("code", "METHOD_NOT_ALLOWED", "message", "not supported");
          }
          byte[] bytes = ContractJson.write(body).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 5000, false)
            .run();
    assertThat(result.passed()).isFalse();
    assertThat(result.phases().stream().flatMap(p -> p.details().stream()))
        .anySatisfy(d -> assertThat(d).contains("reasonCode").contains("null"));
  }

  /** leg() must FAIL when a REJECTED leg is missing reasonCode entirely. */
  @Test
  void legFailsWhenReasonCodeIsMissingOnRejectedLeg() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          int status = 200;
          Object body;
          if (path.endsWith("/health")) {
            body = Map.of("status", "UP", "contractVersions", List.of("finsim/v1"));
          } else if (path.endsWith("/capabilities")) {
            body =
                Map.of(
                    "institutionType", "BANK",
                    "capabilities", List.of("ACCOUNT_DEBIT", "ACCOUNT_CREDIT", "STATUS_QUERY"),
                    "currencies", List.of("USD"));
          } else if (exchange.getRequestMethod().equals("POST")) {
            String raw =
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            @SuppressWarnings("unchecked")
            Map<String, Object> req = (Map<String, Object>) ContractJson.parse(raw);
            @SuppressWarnings("unchecked")
            Map<String, Object> money = (Map<String, Object>) req.get("money");
            String id = (String) req.get("transactionId");
            String direction = (String) req.get("direction");
            // Any amount triggers rejection, but we omit reasonCode – violates contract
            status = 422;
            body = Map.of("code", "AM04", "message", "Insufficient funds");
            // Status-query response omits reasonCode
            exchange.setAttribute(
                "leg",
                Map.of(
                    "transactionId",
                    id,
                    "direction",
                    direction,
                    "status",
                    "REJECTED",
                    // reasonCode intentionally absent
                    "provenance",
                    "SYNTHETIC"));
          } else {
            // Status query: return a REJECTED leg with no reasonCode
            String id = path.substring(path.lastIndexOf('/') + 1);
            body =
                Map.of(
                    "transactionId", id,
                    "direction", "DEBIT",
                    "status", "REJECTED",
                    // reasonCode intentionally absent
                    "provenance", "SYNTHETIC");
          }
          byte[] bytes = ContractJson.write(body).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 5000, false)
            .run();
    assertThat(result.passed()).isFalse();
    assertThat(result.phases().stream().flatMap(p -> p.details().stream()))
        .anySatisfy(d -> assertThat(d).contains("reasonCode").contains("REJECTED"));
  }

  /** errorShape() must FAIL when error.code is absent from an error response. */
  @Test
  void errorShapeFailsWhenCodeIsMissing() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          int status = 200;
          Object body;
          if (path.endsWith("/health")) {
            body = Map.of("status", "UP", "contractVersions", List.of("finsim/v1"));
          } else if (path.endsWith("/capabilities")) {
            body =
                Map.of(
                    "institutionType", "BANK",
                    "capabilities", List.of("ACCOUNT_DEBIT", "ACCOUNT_CREDIT", "STATUS_QUERY"),
                    "currencies", List.of("USD"));
          } else if (exchange.getRequestMethod().equals("POST")) {
            String raw =
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            @SuppressWarnings("unchecked")
            Map<String, Object> req = (Map<String, Object>) ContractJson.parse(raw);
            String id = (String) req.get("transactionId");
            String direction = (String) req.get("direction");
            status = 422;
            // Error response is missing "code" – violates errorShape contract
            body = Map.of("message", "Business rejection without a code");
          } else {
            status = 404;
            body = Map.of("message", "Not found – also missing code");
          }
          byte[] bytes = ContractJson.write(body).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 5000, false)
            .run();
    assertThat(result.passed()).isFalse();
    assertThat(result.phases().stream().flatMap(p -> p.details().stream()))
        .anySatisfy(d -> assertThat(d).contains("error.code"));
  }

  /** a conforming server correctly handles both edge-case probes in Phase 8. */
  @Test
  void edgeCasesPhasePassesOnConformingServer() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String method = exchange.getRequestMethod();
          int status = 200;
          Object body;
          if (path.endsWith("/health")) {
            body = Map.of("status", "UP", "contractVersions", List.of("finsim/v1"));
          } else if (path.endsWith("/capabilities")) {
            body =
                Map.of(
                    "institutionType", "BANK",
                    "capabilities", List.of("ACCOUNT_DEBIT", "ACCOUNT_CREDIT", "STATUS_QUERY"),
                    "currencies", List.of("USD"));
          } else if ("PUT".equals(method)) {
            status = 405;
            body = Map.of("code", "METHOD_NOT_ALLOWED", "message", "PUT is not supported");
          } else if ("POST".equals(method)) {
            if (!"application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type"))) {
              status = 415;
              body = Map.of("code", "UNSUPPORTED_MEDIA_TYPE", "message", "JSON required");
            } else {
              String raw =
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
              @SuppressWarnings("unchecked")
              Map<String, Object> req = (Map<String, Object>) ContractJson.parse(raw);
              @SuppressWarnings("unchecked")
              Map<String, Object> money = (Map<String, Object>) req.get("money");
              if (req.containsKey("unexpected")) {
                status = 400;
                body = Map.of("code", "INVALID_REQUEST", "message", "unknown field");
              } else if (money != null && !(money.get("amount") instanceof String)) {
                // Numeric amount – reject with 400
                status = 400;
                body = Map.of("code", "INVALID_AMOUNT", "message", "amount must be a string");
              } else {
                status = 422;
                body = Map.of("code", "AM04", "message", "rejected");
              }
            }
          } else {
            status = 404;
            body = Map.of("code", "LEG_NOT_FOUND", "message", "not found");
          }
          byte[] bytes = ContractJson.write(body).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    server.start();
    var result =
        new ParticipantVerifier("http://localhost:" + server.getAddress().getPort(), 5000, false)
            .run();
    // Phase 8 (index 7) must PASS
    assertThat(result.phases()).hasSizeGreaterThanOrEqualTo(8);
    assertThat(result.phases().get(7).name()).isEqualTo("Phase 8: Edge case probes");
    assertThat(result.phases().get(7).status()).isEqualTo("PASS");
  }
}
