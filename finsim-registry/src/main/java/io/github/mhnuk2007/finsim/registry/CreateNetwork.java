package io.github.mhnuk2007.finsim.registry;

import java.util.Set;

/** Definition of a custom network to create, idempotently by id. */
public record CreateNetwork(String id, String name, Set<String> currencies) {}
