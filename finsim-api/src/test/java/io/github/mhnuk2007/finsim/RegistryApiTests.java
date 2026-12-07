package io.github.mhnuk2007.finsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class RegistryApiTests {

  @Value("${local.server.port}")
  int port;

  @Autowired DataSource dataSource;

  private final HttpClient http = HttpClient.newHttpClient();

  private HttpResponse<String> get(String path) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        BodyHandlers.ofString());
  }

  private HttpResponse<String> post(String path, String json) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .POST(BodyPublishers.ofString(json))
            .build(),
        BodyHandlers.ofString());
  }

  private HttpResponse<String> patch(String path, String json) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .method("PATCH", BodyPublishers.ofString(json))
            .build(),
        BodyHandlers.ofString());
  }

  private HttpResponse<String> delete(String path) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).DELETE().build(),
        BodyHandlers.ofString());
  }

  private static String uniqueId() {
    return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
  }

  private static String institutionJson(String id, String baseUrl, String capabilities) {
    return """
        {"id":"%s","name":"Test bank","type":"BANK","baseUrl":"%s","capabilities":%s}"""
        .formatted(id, baseUrl, capabilities);
  }

  private static final String ALL = "[\"ACCOUNT_DEBIT\",\"ACCOUNT_CREDIT\",\"STATUS_QUERY\"]";

  @Test
  void registerThenReplayThenConflict() throws Exception {
    String id = uniqueId();
    String body = institutionJson(id, "http://localhost:9500", ALL);

    HttpResponse<String> first = post("/api/v1/institutions", body);
    HttpResponse<String> replay = post("/api/v1/institutions", body);
    HttpResponse<String> conflict =
        post("/api/v1/institutions", institutionJson(id, "http://localhost:9501", ALL));

    assertThat(first.statusCode()).isEqualTo(201);
    assertThat((String) JsonPath.read(first.body(), "$.provenance")).isEqualTo("SYNTHETIC");
    assertThat((String) JsonPath.read(first.body(), "$.status")).isEqualTo("ACTIVE");
    assertThat(replay.statusCode()).isEqualTo(200);
    assertThat(replay.body()).isEqualTo(first.body());
    assertThat(conflict.statusCode()).isEqualTo(409);
    assertThat((String) JsonPath.read(conflict.body(), "$.code"))
        .isEqualTo("INSTITUTION_ALREADY_EXISTS");
  }

  @Test
  void aRegisteredInstitutionCanBeFetchedAndListed() throws Exception {
    String id = uniqueId();
    post("/api/v1/institutions", institutionJson(id, "http://localhost:9500", ALL));

    HttpResponse<String> one = get("/api/v1/institutions/" + id);
    HttpResponse<String> all = get("/api/v1/institutions");

    assertThat(one.statusCode()).isEqualTo(200);
    assertThat((String) JsonPath.read(one.body(), "$.id")).isEqualTo(id);
    assertThat(all.statusCode()).isEqualTo(200);
    List<String> ids = JsonPath.read(all.body(), "$[*].id");
    assertThat(ids).contains(id, "bank-a", "bank-b");
  }

  @Test
  void anUnknownInstitutionIs404() throws Exception {
    HttpResponse<String> response = get("/api/v1/institutions/no-such-bank");

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat((String) JsonPath.read(response.body(), "$.code"))
        .isEqualTo("INSTITUTION_NOT_FOUND");
  }

  @Test
  void aMetadataAddressAndAMalformedBodyAreBadRequests() throws Exception {
    HttpResponse<String> metadata =
        post("/api/v1/institutions", institutionJson(uniqueId(), "http://169.254.169.254", ALL));
    HttpResponse<String> malformed = post("/api/v1/institutions", "{ nope");

    assertThat(metadata.statusCode()).isEqualTo(400);
    assertThat((String) JsonPath.read(metadata.body(), "$.code")).isEqualTo("INVALID_INSTITUTION");
    assertThat(malformed.statusCode()).isEqualTo(400);
    assertThat((String) JsonPath.read(malformed.body(), "$.code")).isEqualTo("INVALID_REQUEST");
  }

  @Test
  void theSandboxNetworkListsBothSampleBanks() throws Exception {
    HttpResponse<String> response = get("/api/v1/networks/sandbox");

    assertThat(response.statusCode()).isEqualTo(200);
    List<String> members = JsonPath.read(response.body(), "$.memberIds");
    List<String> currencies = JsonPath.read(response.body(), "$.currencies");
    assertThat(members).contains("bank-a", "bank-b");
    assertThat(currencies).containsExactly("USD");
    assertThat((String) JsonPath.read(response.body(), "$.scheme.workflow"))
        .isEqualTo("wf.transfer.v1");
    assertThat((String) JsonPath.read(response.body(), "$.provenance")).isEqualTo("SYNTHETIC");
  }

  @Test
  void anInstitutionCanJoinTheNetwork() throws Exception {
    String id = uniqueId();
    post("/api/v1/institutions", institutionJson(id, "http://localhost:9500", ALL));

    HttpResponse<String> joined =
        post("/api/v1/networks/sandbox/members", "{\"institutionId\":\"" + id + "\"}");
    HttpResponse<String> unknown =
        post("/api/v1/networks/sandbox/members", "{\"institutionId\":\"ghost-bank\"}");
    HttpResponse<String> noNetwork =
        post("/api/v1/networks/nope/members", "{\"institutionId\":\"" + id + "\"}");

    assertThat(joined.statusCode()).isEqualTo(200);
    List<String> members = JsonPath.read(joined.body(), "$.memberIds");
    assertThat(members).contains(id);
    assertThat(unknown.statusCode()).isEqualTo(404);
    assertThat(noNetwork.statusCode()).isEqualTo(404);
    assertThat((String) JsonPath.read(noNetwork.body(), "$.code")).isEqualTo("NETWORK_NOT_FOUND");
  }

  @Test
  void institutionStatusCanBeSuspendedAndReactivated() throws Exception {
    var suspended = patch("/api/v1/institutions/bank-a", "{\"status\":\"SUSPENDED\"}");
    assertThat(suspended.statusCode()).isEqualTo(200);
    assertThat(JsonPath.<String>read(suspended.body(), "$.status")).isEqualTo("SUSPENDED");

    var active = patch("/api/v1/institutions/bank-a", "{\"status\":\"ACTIVE\"}");
    assertThat(active.statusCode()).isEqualTo(200);
    assertThat(JsonPath.<String>read(active.body(), "$.status")).isEqualTo("ACTIVE");

    var unknown = patch("/api/v1/institutions/ghost", "{\"status\":\"ACTIVE\"}");
    assertThat(unknown.statusCode()).isEqualTo(404);
    for (String body : List.of("{\"status\":\"BROKEN\"}", "{}", "{ nope")) {
      var invalid = patch("/api/v1/institutions/bank-a", body);
      assertThat(invalid.statusCode()).as(body).isEqualTo(400);
    }
  }

  @Test
  void removingNetworkMemberReturnsNoContentAndMissingCasesAreNotFound() throws Exception {
    String id = uniqueId();
    post("/api/v1/institutions", institutionJson(id, "http://localhost:9500", ALL));
    post("/api/v1/networks/sandbox/members", "{\"institutionId\":\"" + id + "\"}");

    assertThat(delete("/api/v1/networks/sandbox/members/" + id).statusCode()).isEqualTo(204);
    assertThat(get("/api/v1/institutions/" + id).statusCode()).isEqualTo(200);
    assertThat(delete("/api/v1/networks/sandbox/members/" + id).statusCode()).isEqualTo(404);
    assertThat(delete("/api/v1/networks/missing/members/" + id).statusCode()).isEqualTo(404);
  }

  @Test
  void dynamicNetworkDirectoryReturnsActiveParticipantsAndRejectsUnknownNetwork() throws Exception {
    HttpResponse<String> response = get("/api/v1/networks/sandbox/directory");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat((String) JsonPath.read(response.body(), "$.networkId")).isEqualTo("sandbox");
    assertThat((String) JsonPath.read(response.body(), "$.name")).isEqualTo("Sandbox");
    List<String> currencies = JsonPath.read(response.body(), "$.currencies");
    assertThat(currencies).containsExactly("USD");

    List<String> participantIds = JsonPath.read(response.body(), "$.participants[*].id");
    assertThat(participantIds).contains("bank-a", "bank-b");

    List<String> baseUrls = JsonPath.read(response.body(), "$.participants[*].baseUrl");
    assertThat(baseUrls).contains("http://localhost:9001", "http://localhost:9002");

    List<String> statuses = JsonPath.read(response.body(), "$.participants[*].status");
    assertThat(statuses).containsOnly("ACTIVE");

    HttpResponse<String> unknown = get("/api/v1/networks/ghost-net/directory");
    assertThat(unknown.statusCode()).isEqualTo(404);
    assertThat((String) JsonPath.read(unknown.body(), "$.code")).isEqualTo("NETWORK_NOT_FOUND");
  }

  private static String networkJson(String id, String name, String currencies) {
    return "{\"id\":\"%s\",\"name\":\"%s\",\"currencies\":%s}".formatted(id, name, currencies);
  }

  @Test
  void createNetworkThenReplayAndConflictPreservesItsDefinitionAndMembership() throws Exception {
    String id = uniqueId();
    var first = post("/api/v1/networks", networkJson(id, " Custom ", "[\"USD\",\"EUR\"]"));
    assertThat(first.statusCode()).isEqualTo(201);
    assertThat(JsonPath.<String>read(first.body(), "$.name")).isEqualTo("Custom");
    assertThat(JsonPath.<String>read(first.body(), "$.provenance")).isEqualTo("SYNTHETIC");
    assertThat(JsonPath.<List<String>>read(first.body(), "$.memberIds")).isEmpty();
    assertThat(JsonPath.<String>read(first.body(), "$.scheme.workflow"))
        .isEqualTo("wf.transfer.v1");
    var replay = post("/api/v1/networks", networkJson(id, "Custom", "[\"EUR\",\"USD\",\"USD\"]"));
    assertThat(replay.statusCode()).isEqualTo(200);
    assertThat(replay.body()).isEqualTo(first.body());
    assertThat(
            post("/api/v1/networks/" + id + "/members", "{\"institutionId\":\"bank-a\"}")
                .statusCode())
        .isEqualTo(200);
    for (String body :
        List.of(
            networkJson(id, "Other", "[\"USD\",\"EUR\"]"),
            networkJson(id, "Custom", "[\"USD\"]"))) {
      var conflict = post("/api/v1/networks", body);
      assertThat(conflict.statusCode()).isEqualTo(409);
      assertThat(JsonPath.<String>read(conflict.body(), "$.code"))
          .isEqualTo("NETWORK_ALREADY_EXISTS");
    }
    var memberReplay = post("/api/v1/networks", networkJson(id, "Custom", "[\"USD\",\"EUR\"]"));
    assertThat(memberReplay.statusCode()).isEqualTo(200);
    assertThat(JsonPath.<List<String>>read(memberReplay.body(), "$.memberIds"))
        .containsExactly("bank-a");
    var detail = get("/api/v1/networks/" + id);
    assertThat(detail.statusCode()).isEqualTo(200);
    assertThat(detail.body()).isEqualTo(memberReplay.body());
    var listing = get("/api/v1/networks");
    assertThat(listing.statusCode()).isEqualTo(200);
    assertThat(JsonPath.<List<String>>read(listing.body(), "$[*].id").stream().filter(id::equals))
        .hasSize(1);
    var directory = get("/api/v1/networks/" + id + "/directory");
    assertThat(directory.statusCode()).isEqualTo(200);
    assertThat(JsonPath.<List<String>>read(directory.body(), "$.participants[*].id"))
        .containsExactly("bank-a");
  }

  @Test
  void invalidNetworkFieldsDoNotCreateNetworks() throws Exception {
    String id = uniqueId();
    for (String body :
        List.of(
            "{}",
            "{\"name\":\"Custom\",\"currencies\":[\"USD\"]}",
            "{\"id\":null,\"name\":\"Custom\",\"currencies\":[\"USD\"]}",
            networkJson("", "Custom", "[\"USD\"]"),
            networkJson("a", "Custom", "[\"USD\"]"),
            networkJson("a".repeat(64), "Custom", "[\"USD\"]"),
            networkJson("Bad-id", "Custom", "[\"USD\"]"),
            networkJson("-bad", "Custom", "[\"USD\"]"),
            networkJson("bad id", "Custom", "[\"USD\"]"),
            "{\"id\":\"" + id + "\",\"currencies\":[\"USD\"]}",
            "{\"id\":\"" + id + "\",\"name\":null,\"currencies\":[\"USD\"]}",
            networkJson(id, "", "[\"USD\"]"),
            networkJson(id, "   ", "[\"USD\"]"),
            networkJson(id, "x".repeat(101), "[\"USD\"]"),
            networkJson(id, " " + "x".repeat(99) + " ", "[\"USD\"]"),
            "{\"id\":\"" + id + "\",\"name\":\"Custom\"}",
            networkJson(id, "Custom", "null"),
            networkJson(id, "Custom", "[]"),
            networkJson(id, "Custom", "[null]"),
            networkJson(id, "Custom", "[\"usd\"]"),
            networkJson(id, "Custom", "[\"US\"]"),
            networkJson(id, "Custom", "[\"USDD\"]"),
            networkJson(id, "Custom", "[\" USD\"]"),
            networkJson(id, "Custom", "[\"\"]"))) {
      var response = post("/api/v1/networks", body);
      assertThat(response.statusCode()).as(body).isEqualTo(400);
      assertThat(JsonPath.<String>read(response.body(), "$.code"))
          .as(body)
          .isEqualTo("INVALID_INSTITUTION");
    }
    assertThat(get("/api/v1/networks/" + id).statusCode()).isEqualTo(404);
    var ids = JsonPath.<List<String>>read(get("/api/v1/networks").body(), "$[*].id");
    assertThat(ids).doesNotContain(id, "a", "a".repeat(64), "Bad-id", "-bad", "bad id");
  }

  @Test
  void networkValidationRunsBeforeConflictDetection() throws Exception {
    String id = uniqueId();
    String valid = networkJson(id, "Custom", "[\"USD\"]");
    assertThat(post("/api/v1/networks", valid).statusCode()).isEqualTo(201);
    var invalid = post("/api/v1/networks", networkJson(id, " ", "[\"USD\"]"));
    assertThat(invalid.statusCode()).isEqualTo(400);
    assertThat(post("/api/v1/networks", valid).statusCode()).isEqualTo(200);
  }

  @Test
  void networkSlugAndNameBoundariesAreAccepted() throws Exception {
    for (String id : List.of("n0", "n".repeat(63))) {
      var response = post("/api/v1/networks", networkJson(id, "x".repeat(100), "[\"USD\"]"));
      assertThat(response.statusCode()).isEqualTo(201);
    }
  }

  @Test
  void malformedAndMissingNetworkBodiesAreInvalidRequests() throws Exception {
    for (String body : List.of("{ nope", "", "null", "[]")) {
      var response = post("/api/v1/networks", body);
      assertThat(response.statusCode()).as(body).isEqualTo(400);
      assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("INVALID_REQUEST");
    }
  }

  @Test
  void concurrentIdenticalNetworkCreationReturnsOneCreatedAndOnlySuccessfulReplays()
      throws Exception {
    assertConcurrentNetworkCreation(false);
  }

  @Test
  void concurrentConflictingNetworkCreationReturnsOneCreatedAndOnlyDefinitionConflicts()
      throws Exception {
    assertConcurrentNetworkCreation(true);
  }

  private void assertConcurrentNetworkCreation(boolean conflicting) throws Exception {
    int requests = 8;
    String id = uniqueId();
    var barrier = new CyclicBarrier(requests);
    var executor = Executors.newFixedThreadPool(requests);
    List<Future<HttpResponse<String>>> futures = new ArrayList<>();
    try (var blocker = dataSource.getConnection()) {
      blocker.setAutoCommit(false);
      try (var statement = blocker.createStatement()) {
        // Allow reads but hold all inserts until every request reaches persistence.
        // Eight requests plus this connection fit within the default ten-connection pool.
        statement.execute("LOCK TABLE registry_networks IN SHARE MODE");
        try {
          for (int i = 0; i < requests; i++) {
            String name = conflicting ? "Custom " + i : (i % 2 == 0 ? " Custom " : "Custom");
            String currencies = i % 2 == 0 ? "[\"USD\",\"EUR\"]" : "[\"EUR\",\"USD\",\"USD\"]";
            futures.add(
                executor.submit(
                    () -> {
                      barrier.await(30, TimeUnit.SECONDS);
                      return post("/api/v1/networks", networkJson(id, name, currencies));
                    }));
          }
          long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
          int waiting = 0;
          while (waiting < requests && System.nanoTime() < deadline) {
            statement.execute("SELECT pg_stat_clear_snapshot()");
            try (var rows =
                statement.executeQuery(
                    """
                SELECT count(*) FROM pg_stat_activity
                WHERE wait_event_type = 'Lock'
                  AND lower(query) LIKE '%insert into registry_networks%'
                """)) {
              rows.next();
              waiting = rows.getInt(1);
            }
            if (waiting < requests) {
              Thread.sleep(20);
            }
          }
          assertThat(waiting)
              .as("all requests must reach the insert before release")
              .isEqualTo(requests);
        } finally {
          blocker.rollback();
        }
      }
      List<HttpResponse<String>> responses = new ArrayList<>();
      for (var future : futures) {
        responses.add(future.get(30, TimeUnit.SECONDS));
      }
      assertThat(responses).filteredOn(r -> r.statusCode() == 201).hasSize(1);
      var created = responses.stream().filter(r -> r.statusCode() == 201).findFirst().orElseThrow();
      for (var response : responses) {
        if (response.statusCode() == 201) {
          continue;
        }
        assertThat(response.statusCode()).as(response.body()).isEqualTo(conflicting ? 409 : 200);
        if (conflicting) {
          assertThat(JsonPath.<String>read(response.body(), "$.code"))
              .isEqualTo("NETWORK_ALREADY_EXISTS");
        } else {
          assertThat(response.body()).isEqualTo(created.body());
        }
      }
      assertThat(get("/api/v1/networks/" + id).body()).isEqualTo(created.body());
      assertThat(
              JsonPath.<List<String>>read(get("/api/v1/networks").body(), "$[*].id").stream()
                  .filter(id::equals))
          .hasSize(1);
    } finally {
      executor.shutdownNow();
    }
  }
}
