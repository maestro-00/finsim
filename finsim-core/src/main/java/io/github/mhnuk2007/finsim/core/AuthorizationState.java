package io.github.mhnuk2007.finsim.core;

public enum AuthorizationState {
  AUTHORIZED,
  PARTIALLY_CAPTURED,
  CAPTURED,
  VOIDED,
  EXPIRED;

  public boolean isOpen() {
    return this == AUTHORIZED || this == PARTIALLY_CAPTURED;
  }
}
