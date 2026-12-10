package io.github.mhnuk2007.finsim;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mhnuk2007.finsim.core.ApiErrorCode;
import io.github.mhnuk2007.finsim.core.ReasonCode;
import io.github.mhnuk2007.finsim.registry.Capability;
import io.github.mhnuk2007.finsim.registry.RegistryException;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.AdminDisabled;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.CapabilityNotSupported;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.InstitutionAlreadyExists;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.InstitutionNotFound;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.InstitutionSuspended;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.InvalidInstitution;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.NetworkAlreadyExists;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.NetworkNotFound;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.NotAMember;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Keeps the platform's error vocabulary in one place: {@link ApiErrorCode}, the registry exceptions
 * that surface as HTTP errors, and the examples documented in the OpenAPI contract.
 */
class ErrorCodeContractTest {

  /**
   * Codes the registry returns as HTTP errors that are deliberately NOT in {@link ApiErrorCode}
   * because they are also FinSim-emitted {@link ReasonCode}s ({@code Transfer.reject} refuses a
   * FINSIM-emitted reason code that matches an {@link ApiErrorCode}).
   */
  private static final Set<String> SHARED_WITH_REASON_CODE = Set.of("CAPABILITY_NOT_SUPPORTED");

  private static List<RegistryException> registryExceptions() {
    return List.of(
        new AdminDisabled(),
        new InvalidInstitution("message"),
        new InstitutionNotFound("bank-x"),
        new InstitutionAlreadyExists("bank-x"),
        new NetworkAlreadyExists("net-x"),
        new NetworkNotFound("net-x"),
        new NotAMember("net-x", "bank-x"),
        new CapabilityNotSupported("bank-x", Capability.values()[0]),
        new InstitutionSuspended("bank-x"));
  }

  @SuppressWarnings("unchecked")
  private static List<String> contractErrorCodeExamples() throws IOException {
    Path contract =
        Path.of("..", "contract", "finsim-v1.openapi.yaml").toAbsolutePath().normalize();
    try (Reader reader = Files.newBufferedReader(contract)) {
      Map<String, Object> doc = new Yaml().load(reader);
      Map<String, Object> components = (Map<String, Object>) doc.get("components");
      Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
      Map<String, Object> error = (Map<String, Object>) schemas.get("Error");
      Map<String, Object> properties = (Map<String, Object>) error.get("properties");
      Map<String, Object> code = (Map<String, Object>) properties.get("code");
      return ((List<Object>) code.get("examples")).stream().map(String::valueOf).toList();
    }
  }

  @Test
  @DisplayName(
      "Issue #192: every registry exception code is an ApiErrorCode or a shared ReasonCode")
  void registryExceptionCodesAreKnown() {
    for (RegistryException ex : registryExceptions()) {
      String code = ex.code();
      if (SHARED_WITH_REASON_CODE.contains(code)) {
        assertThat(ReasonCode.isKnown(code)).as("%s must be a ReasonCode", code).isTrue();
        assertThat(ApiErrorCode.find(code)).as("%s must stay out of ApiErrorCode", code).isEmpty();
      } else {
        assertThat(ApiErrorCode.find(code))
            .as("registry code %s must be listed in ApiErrorCode", code)
            .isPresent();
      }
    }
  }

  @Test
  @DisplayName("Issue #192: the contract's Error.code examples list every ApiErrorCode")
  void contractExamplesListEveryApiErrorCode() throws IOException {
    List<String> examples = contractErrorCodeExamples();
    for (ApiErrorCode apiCode : ApiErrorCode.values()) {
      assertThat(examples)
          .as("contract Error.code examples must include %s", apiCode.code())
          .contains(apiCode.code());
    }
  }

  @Test
  @DisplayName("Issue #192: every Error.code example in the contract is a known code")
  void contractExamplesAreAllKnownCodes() throws IOException {
    for (String example : contractErrorCodeExamples()) {
      assertThat(ApiErrorCode.find(example).isPresent() || ReasonCode.isKnown(example))
          .as("contract example '%s' is neither an ApiErrorCode nor a ReasonCode", example)
          .isTrue();
    }
  }
}
