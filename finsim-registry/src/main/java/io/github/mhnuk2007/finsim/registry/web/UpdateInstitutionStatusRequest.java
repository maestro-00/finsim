package io.github.mhnuk2007.finsim.registry.web;

import io.github.mhnuk2007.finsim.registry.InstitutionStatus;
import io.github.mhnuk2007.finsim.registry.RegistryExceptions.InvalidInstitution;

record UpdateInstitutionStatusRequest(String status) {

  InstitutionStatus toStatus() {
    if (status == null) {
      throw new InvalidInstitution("status must be ACTIVE or SUSPENDED.");
    }
    try {
      return InstitutionStatus.valueOf(status);
    } catch (IllegalArgumentException e) {
      throw new InvalidInstitution("status must be ACTIVE or SUSPENDED.");
    }
  }
}
