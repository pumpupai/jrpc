package com.pumpup.jrpc.helidon;

import org.jspecify.annotations.Nullable;

import io.helidon.json.binding.Json;

import com.pumpup.jrpc.api.RpcError;

/// Helidon-side wire form of `RpcError`. `jrpc-api`'s record is plain (zero deps);
/// this `@Json.Entity` mirror lets Helidon's compile-time JSON Binding generate a
/// converter so `ServerResponse.send(...)` can write the envelope directly.
@Json.Entity
record RpcErrorEntity(String code, String message, String requestId, @Nullable Object details) {
  static RpcErrorEntity of(RpcError e) {
    return new RpcErrorEntity(e.code(), e.message(), e.requestId(), e.details());
  }
}
