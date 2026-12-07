package io.github.mhnuk2007.finsim.registry.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "finsim.platform")
public record PlatformAdminProperties(@DefaultValue("true") boolean adminEnabled) {}
