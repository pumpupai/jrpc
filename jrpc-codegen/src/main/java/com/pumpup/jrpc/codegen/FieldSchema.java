package com.pumpup.jrpc.codegen;

/// Mini-AST for a runtime schema descriptor — the JS object that `runtime.ts` walks at
/// serialize/deserialize time to convert between wire JSON and rich TS values
/// (`Temporal.Instant` rehydration, `null` ↔ empty `Optional`, refs, arrays, etc.).
///
/// Each variant knows how to render itself as a TS expression (a JS object literal).
sealed interface FieldSchema {

  /// Render this schema entry as a TypeScript object literal.
  String renderTs();

  /// Passthrough — `string | number | boolean`. Runtime does no conversion.
  enum Scalar implements FieldSchema {
    INSTANCE;

    /// `{ kind: "scalar" }` — passthrough.
    @Override
    public String renderTs() {
      return "{ kind: \"scalar\" }";
    }
  }

  /// Temporal type. `tag` is one of `instant`, `plainDate`, `plainTime`, `plainDateTime`,
  /// `zonedDateTime`, `duration`, `period`. Runtime calls `Temporal.<Tag>.from(s)` on
  /// deserialize and `value.toString()` on serialize.
  record TemporalKind(String tag) implements FieldSchema {

    /// `{ kind: "<tag>" }` — runtime dispatches on the tag.
    @Override
    public String renderTs() {
      return "{ kind: \"%s\" }".formatted(tag);
    }
  }

  /// Reference to another `__schemas` entry by simple name — runtime recurses.
  record Ref(String name) implements FieldSchema {

    /// `{ kind: "ref", name: "<Name>" }` — pointer into the same `__schemas` map.
    @Override
    public String renderTs() {
      return "{ kind: \"ref\", name: \"%s\" }".formatted(name);
    }
  }

  /// `T[]` — runtime walks the inner schema for each element.
  record ArrayOf(FieldSchema items) implements FieldSchema {

    /// `{ kind: "array", items: <inner> }`.
    @Override
    public String renderTs() {
      return "{ kind: \"array\", items: %s }".formatted(items.renderTs());
    }
  }

  /// `T | null` — runtime short-circuits on `null` / missing values.
  record Optional(FieldSchema inner) implements FieldSchema {

    /// `{ kind: "optional", inner: <inner> }`.
    @Override
    public String renderTs() {
      return "{ kind: \"optional\", inner: %s }".formatted(inner.renderTs());
    }
  }

  /// `Record<string, T>` — runtime walks each value entry.
  record MapOf(FieldSchema values) implements FieldSchema {

    /// `{ kind: "map", values: <inner> }`.
    @Override
    public String renderTs() {
      return "{ kind: \"map\", values: %s }".formatted(values.renderTs());
    }
  }
}
