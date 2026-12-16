package io.github.mhnuk2007.finsim.authorization;

public final class AuthorizationException extends RuntimeException {
  private final int status;
  private final String code;
  private final String transferId;

  public AuthorizationException(int status, String code, String message) {
    this(status, code, message, null);
  }

  public AuthorizationException(int status, String code, String message, String transferId) {
    super(message);
    this.status = status;
    this.code = code;
    this.transferId = transferId;
  }

  public int status() {
    return status;
  }

  public String code() {
    return code;
  }

  public String transferId() {
    return transferId;
  }
}
