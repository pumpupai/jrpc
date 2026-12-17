package com.pumpup.jrpc.api;

import org.jspecify.annotations.Nullable;

/// Wire-level error envelope sent on non-2xx responses. Top-level (not wrapped in
/// `{ error: ... }`). Plain record — each web-framework binding owns its own JSON
/// serialisation (e.g. `jrpc-helidon` wraps this in `RpcErrorEntity` with `@Json.Entity`).
public record RpcError(String code, String message, String requestId, @Nullable Object details) {
}
