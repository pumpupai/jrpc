package com.pumpup.jrpc.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Read-only procedure. Exposed as `GET /api/{prefix}.{method}?input=<URL-encoded JSON>`,
/// with POST fallback when the serialized input exceeds the configured size limit.
/// Moves to HTTP `QUERY` once supported.
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Query {
}
