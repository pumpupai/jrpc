package com.pumpup.jrpc.helidon;

import java.time.Duration;
import java.util.Map;

import io.helidon.builder.api.Option;
import io.helidon.builder.api.Prototype;

/// Runtime configuration for the RPC adapter, sourced from the `jrpc` section
/// of `application.conf`. Generated `RpcConfig` lives in the same package.
@Prototype.Blueprint
@Prototype.Configured("jrpc")
interface RpcConfigBlueprint {

  /// Each `@RpcEndpoint(surface = …)` name → its URL prefix: `surfaces { spa = "/api" }` serves
  /// `spa` endpoints at routes like `/api/demo.hello`.
  @Option.Configured
  @Option.Singular
  Map<String, String> surfaces();

  /// SSE keep-alive interval. Default `PT15S` (15 seconds). Sent as `: keep-alive`
  /// SSE comments to keep proxies / browsers from idling the long-lived connection.
  /// Configured as an ISO-8601 string in `application.conf` (`PT30S`, `PT1M`, etc.);
  /// Helidon's builder parses it into a `Duration`.
  @Option.Configured
  @Option.Default("PT15S")
  Duration sseKeepAliveInterval();
}
