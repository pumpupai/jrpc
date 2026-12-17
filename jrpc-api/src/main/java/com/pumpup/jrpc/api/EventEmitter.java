package com.pumpup.jrpc.api;

/// Sink for `@Subscription` procedures to emit events one at a time.
///
/// Procedures take an `EventEmitter<E>` parameter (auto-injected by the dispatcher,
/// like `AuthContext` / `SubscriptionContext`) and call `send(event)` whenever
/// they have a new event for the client. The framework runs the procedure on
/// Helidon's request virtual thread, so blocking calls (`Thread.sleep`, file I/O,
/// `WebClient` requests, etc.) are cheap and idiomatic.
///
/// Lifecycle:
/// - **Normal completion**: procedure returns. Framework closes the SSE stream.
/// - **Error**: procedure throws. Framework logs and closes the stream.
/// - **Client disconnect**: `send(...)` throws on the next call (the underlying
///   sink is closed). Procedure should let it propagate.
/// - **`InterruptedException`**: when the request thread is interrupted (e.g.
///   server shutdown), `Thread.sleep` and other blocking calls wake. Procedure
///   should let it propagate.
public interface EventEmitter<E> {
  /// Write one event. May block briefly under backpressure; throws once the
  /// stream is closed (client disconnect, response error, etc).
  void send(E event);
}
