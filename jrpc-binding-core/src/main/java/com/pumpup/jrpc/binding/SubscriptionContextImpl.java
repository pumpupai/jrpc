package com.pumpup.jrpc.binding;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

import com.pumpup.jrpc.api.SubscriptionContext;

/// Concrete `SubscriptionContext` built per-request from the `Last-Event-ID`
/// HTTP header. `EMPTY` is reused for the (common) case where no header is
/// present and for non-subscription invocations that never observe it.
public record SubscriptionContextImpl(Optional<String> lastEventId) implements SubscriptionContext {
  public static final SubscriptionContext EMPTY = new SubscriptionContextImpl(Optional.empty());

  /// Promote a header value (possibly null/blank) to a `SubscriptionContext`.
  public static SubscriptionContext of(@Nullable String header) {
    if (header == null || header.isBlank())
      return EMPTY;
    return new SubscriptionContextImpl(Optional.of(header));
  }
}
