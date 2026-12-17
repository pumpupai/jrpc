package com.pumpup.jrpc.api;

/// Marker interface implemented by every `@RpcEndpoint` class. Allows the Helidon
/// adapter to discover endpoints via `List<RpcBean>` injection from the service
/// registry — no reflection scanning at boot.
///
/// Convention:
/// ```java
/// @Service.Singleton
/// @RpcEndpoint(prefix = "demo", surface = "spa")
/// public class DemoEndpoint implements RpcBean {
///   @Query HelloOutput hello(HelloInput in) { ... }
/// }
/// ```
public interface RpcBean {
}
