package io.github.mhnuk2007.finsim.registry;

/** A created network or an existing network with the same definition. */
public record NetworkCreationResult(Network network, boolean created) {}
