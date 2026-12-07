package io.github.mhnuk2007.finsim.registry.internal;

import io.github.mhnuk2007.finsim.registry.RegistryExceptions.AdminDisabled;
import org.springframework.stereotype.Component;

/** Guards registry mutation endpoints in hosted production deployments. */
@Component
public class RegistryAdminGuard {

  private final PlatformAdminProperties properties;

  public RegistryAdminGuard(PlatformAdminProperties properties) {
    this.properties = properties;
  }

  public void requireAdminEnabled() {
    if (!properties.adminEnabled()) {
      throw new AdminDisabled();
    }
  }
}
