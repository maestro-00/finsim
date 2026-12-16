package io.github.mhnuk2007.finsim.transfer;

import io.github.mhnuk2007.finsim.core.Transfer;
import java.util.Optional;

/** Extension for resolving transfers whose local settlement belongs to card authorization. */
public interface AuthorizationCaptureResolution {
  Optional<Transfer> resolveCapture(String transactionId);
}
