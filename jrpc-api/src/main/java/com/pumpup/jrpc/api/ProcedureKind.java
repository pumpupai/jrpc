package com.pumpup.jrpc.api;

/// The three kinds of RPC procedure — read-only `Query`, state-changing `Mutation`,
/// and SSE-streaming `Subscription`. Used by both the codegen (to emit the right TS
/// factory call) and the Helidon adapter (to register the right HTTP routes).
public enum ProcedureKind {
  QUERY,
  MUTATION,
  SUBSCRIPTION
}
