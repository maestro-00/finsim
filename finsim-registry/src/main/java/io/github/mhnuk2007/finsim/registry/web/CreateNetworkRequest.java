package io.github.mhnuk2007.finsim.registry.web;

import io.github.mhnuk2007.finsim.registry.CreateNetwork;
import java.util.Set;

public record CreateNetworkRequest(String id, String name, Set<String> currencies) {
  CreateNetwork toCommand() {
    return new CreateNetwork(id, name, currencies);
  }
}
