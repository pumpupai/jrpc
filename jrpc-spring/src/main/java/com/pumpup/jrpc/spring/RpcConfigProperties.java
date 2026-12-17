package com.pumpup.jrpc.spring;

import java.time.Duration;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/// Runtime config for the Spring RPC binding, bound from the `jrpc.*`
/// keys in `application.yml` (or any Spring property source).
///
/// @param surfaces each `@RpcEndpoint(surface = …)` name → its base path, e.g.
///        `jrpc.surfaces.spa: /rpc` serves `spa` endpoints at `/rpc/{prefix}.{method}`
@ConfigurationProperties(prefix = "jrpc")
public record RpcConfigProperties(
    Map<String, String> surfaces,
    Duration sseKeepAliveInterval) {
  public RpcConfigProperties {
    if (surfaces == null)
      surfaces = Map.of();
    if (sseKeepAliveInterval == null)
      sseKeepAliveInterval = Duration.ofSeconds(15);
  }

  /// The base path of `surface`; throws when it is not configured.
  String basePathOf(String surface) {
    var basePath = surfaces.get(surface);
    if (basePath == null) {
      throw new IllegalStateException("RPC surface '%s' has no jrpc.surfaces.%s".formatted(surface, surface));
    }
    return basePath;
  }
}
