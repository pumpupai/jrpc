package com.pumpup.jrpc.helidon;

import java.util.function.Supplier;

import io.helidon.config.Config;
import io.helidon.service.registry.Service;

/// Supplier bridge so generated `RpcConfig` is injectable via DI. Reads the
/// `jrpc` config node into a typed config instance once at construction.
@Service.Singleton
public class RpcConfigProvider implements Supplier<RpcConfig> {

  private final RpcConfig config;

  /// Build the typed config from the root `Config` (nodes under `jrpc`).
  RpcConfigProvider(Config config) {
    this.config = RpcConfig.create(config.get("jrpc"));
  }

  /// Return the cached typed config — same instance per injection.
  @Override
  public RpcConfig get() {
    return config;
  }
}
