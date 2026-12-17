package com.pumpup.jrpc.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Marks a class as a tRPC-style RPC endpoint. Combined with `@Service.Singleton` to be
/// picked up by the Helidon adapter at boot. The `prefix` is the dotted-name prefix used
/// in URLs: methods annotated `@Query`/`@Mutation`/`@Subscription` are exposed under
/// `/{basePath}/{prefix}.{methodName}`.
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface RpcEndpoint {
  String prefix();

  /// The surface the endpoint is served on (e.g. `spa`); the binding's config gives each surface
  /// its base path, and the codegen options `jrpc.<ts|py>.<surface>` its clients.
  String surface();
}
