package com.pumpup.jrpc.api;

import java.util.Optional;

/// Per-request context for `@Subscription` procedures — auto-injected by the
/// dispatcher when a procedure declares an unannotated `SubscriptionContext`
/// parameter. Mirrors the `AuthContext` injection pattern.
///
/// `lastEventId()` carries the SSE `Last-Event-ID` request header. SSE clients
/// (`EventSource`, `@microsoft/fetch-event-source`) populate this automatically
/// on reconnect with the id of the last event they received, letting procedures
/// resume from there. Empty on the initial connection.
public interface SubscriptionContext {
  Optional<String> lastEventId();
}
