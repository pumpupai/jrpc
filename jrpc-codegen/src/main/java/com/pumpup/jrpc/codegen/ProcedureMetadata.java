package com.pumpup.jrpc.codegen;

import com.pumpup.jrpc.api.ProcedureKind;

/// Captured info for one RPC procedure. `inputType` and `outputType` are the simple names of
/// the input and output records, which each emitter qualifies with its own `types` module.
record ProcedureMetadata(
    String prefix,
    String methodName,
    ProcedureKind kind,
    String inputType,
    String outputType) {

  /// `prefix.methodName` — used as the wire-level dotted procedure name.
  String fullName() {
    return "%s.%s".formatted(prefix, methodName);
  }
}
