package com.pumpup.jrpc.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// SSE-streaming procedure. Method must return `void` and declare an
/// `EventEmitter<E>` parameter, where `E` is a `@Json.Entity` record / enum /
/// sealed interface. The procedure runs synchronously on Helidon's request
/// virtual thread, calls `emit.send(event)` per event, and returns when the
/// stream is complete. Blocking calls (`Thread.sleep`, blocking I/O) are
/// idiomatic — vthreads park without pinning.
///
/// Exposed as `POST /api/{prefix}.{method}` with a JSON body and `Content-Type: text/event-stream`.
/// Read-only subscriptions move to HTTP `QUERY` once supported.
/// Each event has a monotonic `id`; clients reconnect via the standard
/// `Last-Event-ID` request header, surfaced via `SubscriptionContext.lastEventId()`.
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Subscription {
}
