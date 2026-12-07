package io.github.mhnuk2007.finsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mhnuk2007.finsim.registry.Capability;
import io.github.mhnuk2007.finsim.registry.CreateNetwork;
import io.github.mhnuk2007.finsim.registry.InstitutionStatus;
import io.github.mhnuk2007.finsim.registry.InstitutionType;
import io.github.mhnuk2007.finsim.registry.NetworkDirectory;
import io.github.mhnuk2007.finsim.registry.RegisterInstitution;
import io.github.mhnuk2007.finsim.registry.Registry;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.CapabilityNotSupported;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.InstitutionAlreadyExists;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.InvalidInstitution;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.NotAMember;
import io.github.mhnuk2007.finsim.registry.Scheme;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RegistryServiceTests {

  @Autowired Registry registry;

  private static String uniqueId() {
    return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
  }

  private static RegisterInstitution bank(String id, Set<Capability> capabilities) {
    return new RegisterInstitution(
        id, "Test bank", InstitutionType.BANK, "http://localhost:9999", capabilities);
  }

  @Test
  void theSandboxNetworkIsSeededWithBothSampleBanks() {
    var sandbox = registry.network("sandbox");

    assertThat(sandbox.memberIds()).contains("bank-a", "bank-b");
    assertThat(sandbox.currencies()).containsExactly("USD");
    assertThat(sandbox.scheme()).isEqualTo(Scheme.SANDBOX_V1);
    assertThat(sandbox.provenance()).isEqualTo("SYNTHETIC");
  }

  @Test
  void registeringTwiceIsIdempotentAndAConflictingDefinitionIsRejected() {
    String id = uniqueId();
    Set<Capability> all =
        Set.of(Capability.ACCOUNT_DEBIT, Capability.ACCOUNT_CREDIT, Capability.STATUS_QUERY);

    var first = registry.register(bank(id, all));
    var replay = registry.register(bank(id, all));

    assertThat(first.created()).isTrue();
    assertThat(replay.created()).isFalse();
    assertThat(replay.institution()).isEqualTo(first.institution());
    assertThatThrownBy(() -> registry.register(bank(id, Set.of(Capability.ACCOUNT_CREDIT))))
        .isInstanceOf(InstitutionAlreadyExists.class);
  }

  @Test
  void invalidRegistrationsAreRejected() {
    Set<Capability> all = Set.of(Capability.ACCOUNT_CREDIT);

    assertThatThrownBy(() -> registry.register(bank("Bad ID!", all)))
        .isInstanceOf(InvalidInstitution.class);
    assertThatThrownBy(() -> registry.register(bank(uniqueId(), Set.of())))
        .isInstanceOf(InvalidInstitution.class);
    assertThatThrownBy(
            () ->
                registry.register(
                    new RegisterInstitution(
                        uniqueId(), "x", InstitutionType.BANK, "http://169.254.169.254", all)))
        .isInstanceOf(InvalidInstitution.class);
  }

  @Test
  void routingRequiresMembershipAndADeclaredCapability() {
    String id = uniqueId();
    registry.register(bank(id, Set.of(Capability.ACCOUNT_CREDIT)));

    assertThatThrownBy(() -> registry.requireRoutable("sandbox", id, Capability.ACCOUNT_CREDIT))
        .isInstanceOf(NotAMember.class);

    registry.addMember("sandbox", id);

    assertThat(registry.requireRoutable("sandbox", id, Capability.ACCOUNT_CREDIT).id())
        .isEqualTo(id);
    assertThatThrownBy(() -> registry.requireRoutable("sandbox", id, Capability.ACCOUNT_DEBIT))
        .isInstanceOf(CapabilityNotSupported.class)
        .hasMessageContaining("ACCOUNT_DEBIT");
  }

  @Test
  void seededBanksAreRoutableForDebitAndCredit() {
    assertThat(registry.requireRoutable("sandbox", "bank-a", Capability.ACCOUNT_DEBIT)).isNotNull();
    assertThat(registry.requireRoutable("sandbox", "bank-b", Capability.ACCOUNT_CREDIT))
        .isNotNull();
  }

  @Test
  void addingAMemberTwiceIsHarmless() {
    String id = uniqueId();
    registry.register(bank(id, Set.of(Capability.ACCOUNT_CREDIT)));

    registry.addMember("sandbox", id);
    var again = registry.addMember("sandbox", id);

    assertThat(again.memberIds().stream().filter(id::equals).count()).isEqualTo(1);
  }

  @Test
  void institutionStatusChangesControlSubsequentRouting() {
    var suspended = registry.updateStatus("bank-a", InstitutionStatus.SUSPENDED);
    assertThat(suspended.status()).isEqualTo(InstitutionStatus.SUSPENDED);
    assertThatThrownBy(
            () -> registry.requireRoutable("sandbox", "bank-a", Capability.ACCOUNT_DEBIT))
        .isInstanceOf(RegistryExceptions.InstitutionSuspended.class);

    var active = registry.updateStatus("bank-a", InstitutionStatus.ACTIVE);
    assertThat(active.status()).isEqualTo(InstitutionStatus.ACTIVE);
    assertThat(registry.requireRoutable("sandbox", "bank-a", Capability.ACCOUNT_DEBIT)).isNotNull();
  }

  @Test
  void removingMembershipLeavesTheInstitutionAndNetworkAndReportsMissingMembership() {
    String id = uniqueId();
    registry.register(bank(id, Set.of(Capability.ACCOUNT_CREDIT)));
    registry.addMember("sandbox", id);

    registry.removeMember("sandbox", id);

    assertThat(registry.institution(id).id()).isEqualTo(id);
    assertThat(registry.network("sandbox").memberIds()).doesNotContain(id);
    assertThatThrownBy(() -> registry.removeMember("sandbox", id))
        .isInstanceOf(RegistryExceptions.MemberNotFound.class);
    assertThatThrownBy(() -> registry.removeMember("unknown-network", id))
        .isInstanceOf(RegistryExceptions.NetworkNotFound.class);
  }

  @Test
  void updatingUnknownInstitutionAndNullStatusAreRejected() {
    assertThatThrownBy(() -> registry.updateStatus("unknown-institution", InstitutionStatus.ACTIVE))
        .isInstanceOf(RegistryExceptions.InstitutionNotFound.class);
    assertThatThrownBy(() -> registry.updateStatus("bank-a", null))
        .isInstanceOf(InvalidInstitution.class);
  }

  @Test
  void directoryDiscoversActiveParticipantsAndCapabilities() {
    var directory = registry.directory("sandbox");

    assertThat(directory.networkId()).isEqualTo("sandbox");
    assertThat(directory.currencies()).containsExactly("USD");
    assertThat(directory.participants())
        .extracting(NetworkDirectory.ParticipantDirectoryEntry::id)
        .contains("bank-a", "bank-b");

    var bankA = directory.findParticipant("bank-a").orElseThrow();
    assertThat(bankA.baseUrl()).isEqualTo("http://localhost:9001");
    assertThat(bankA.capabilities())
        .contains(Capability.ACCOUNT_DEBIT, Capability.ACCOUNT_CREDIT, Capability.STATUS_QUERY);
    assertThat(bankA.status()).isEqualTo(InstitutionStatus.ACTIVE);
    assertThat(bankA.provenance()).isEqualTo("SYNTHETIC");

    var debitorBanks = directory.findByCapability(Capability.ACCOUNT_DEBIT);
    assertThat(debitorBanks)
        .extracting(NetworkDirectory.ParticipantDirectoryEntry::id)
        .contains("bank-a", "bank-b");
  }

  @Test
  void directoryThrowsNetworkNotFoundForUnknownNetwork() {
    assertThatThrownBy(() -> registry.directory("unknown-network"))
        .isInstanceOf(RegistryExceptions.NetworkNotFound.class);
  }

  @Test
  void customNetworkCreationReplaysAndRejectsDifferentDefinitionsWithoutChangingMembers() {
    String id = uniqueId();
    var command = new CreateNetwork(id, " Custom ", Set.of("USD", "EUR"));
    var first = registry.createNetwork(command);
    assertThat(first.created()).isTrue();
    assertThat(first.network().name()).isEqualTo("Custom");
    assertThat(first.network().memberIds()).isEmpty();
    assertThat(first.network().scheme()).isEqualTo(Scheme.SANDBOX_V1);
    assertThat(first.network().provenance()).isEqualTo("SYNTHETIC");
    registry.addMember(id, "bank-a");
    var replay = registry.createNetwork(new CreateNetwork(id, "Custom", Set.of("EUR", "USD")));
    assertThat(replay.created()).isFalse();
    assertThat(replay.network().memberIds()).containsExactly("bank-a");
    for (var conflict :
        List.of(
            new CreateNetwork(id, "Other", command.currencies()),
            new CreateNetwork(id, "Custom", Set.of("USD")))) {
      assertThatThrownBy(() -> registry.createNetwork(conflict))
          .isInstanceOf(RegistryExceptions.NetworkAlreadyExists.class);
    }
    assertThat(registry.network(id)).isEqualTo(replay.network());
    assertThat(registry.networks().stream().filter(n -> n.id().equals(id))).hasSize(1);
    assertThat(registry.directory(id).participants())
        .extracting(NetworkDirectory.ParticipantDirectoryEntry::id)
        .containsExactly("bank-a");
  }

  @Test
  void ensureNetworkKeepsItsPermissiveSeedingBehavior() {
    String id = uniqueId();
    var first = registry.ensureNetwork(id, null, Set.of("USD"));
    assertThat(first.name()).isEqualTo(id);
    assertThat(registry.ensureNetwork(id, "Other", Set.of("EUR"))).isEqualTo(first);
    String blankId = uniqueId();
    assertThat(registry.ensureNetwork(blankId, "  ", Set.of("USD")).name()).isEqualTo(blankId);
  }

  @Test
  void nullNetworkCommandAndNullCurrencyAreValidated() {
    assertThatThrownBy(() -> registry.createNetwork(null)).isInstanceOf(InvalidInstitution.class);
    String id = uniqueId();
    var currencies = new HashSet<String>();
    currencies.add(null);
    assertThatThrownBy(() -> registry.createNetwork(new CreateNetwork(id, "Custom", currencies)))
        .isInstanceOf(InvalidInstitution.class);
    assertThatThrownBy(() -> registry.network(id))
        .isInstanceOf(RegistryExceptions.NetworkNotFound.class);
  }
}
