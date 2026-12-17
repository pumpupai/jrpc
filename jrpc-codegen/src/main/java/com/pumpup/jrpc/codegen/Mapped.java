package com.pumpup.jrpc.codegen;

/// Result of mapping one Java type — both the TS type expression (for `types.ts` field
/// declarations) and the runtime schema descriptor (for the `__schemas` const).
record Mapped(TsType ts, FieldSchema schema) {
}
