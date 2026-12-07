package io.github.mhnuk2007.finsim;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "finsim.platform.admin-enabled=false")
@Import(TestcontainersConfiguration.class)
class RegistryAdminGuardTests {

  @Value("${local.server.port}")
  int port;

  private final HttpClient http = HttpClient.newHttpClient();

  @Test
  void productionAdminGuardBlocksRegistryMutationsButLeavesReadsAvailable() throws Exception {
    var blocked =
        http.send(
            HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/institutions/bank-a"))
                .header("Content-Type", "application/json")
                .method("PATCH", BodyPublishers.ofString("{\"status\":\"SUSPENDED\"}"))
                .build(),
            BodyHandlers.ofString());
    var read =
        http.send(
            HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/institutions/bank-a"))
                .GET()
                .build(),
            BodyHandlers.ofString());

    assertThat(blocked.statusCode()).isEqualTo(403);
    assertThat(blocked.body()).contains("ADMIN_DISABLED");
    assertThat(read.statusCode()).isEqualTo(200);
  }
}
