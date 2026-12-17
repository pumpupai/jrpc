package com.pumpup.jrpc.api;

import org.jspecify.annotations.Nullable;

/// Optional consumer hook mapping application exceptions to [RpcException]s at the dispatcher
/// boundary — keeps the consumer's core/domain layers transport-free. Null = unmapped (500 fallback).
@FunctionalInterface
public interface RpcExceptionTranslator {
  /// The [RpcException] this application exception maps to, or null to leave it unmapped.
  @Nullable
  RpcException translate(Throwable t);
}
