package com.pumpup.jrpc.codegen;

/// Mini-AST for a TypeScript type expression. Each variant knows how to render itself
/// as TS source. Used to build field types in `types.ts` and generic args in `client.ts`.
sealed interface TsType {

  /// Render this type as a TypeScript source-string.
  String render();

  /// A bare scalar like `string`, `number`, `boolean`, `Temporal.Instant` — emitted as-is.
  record Scalar(String name) implements TsType {

    /// The scalar name itself.
    @Override
    public String render() {
      return name;
    }
  }

  /// Reference to a named type — the simple class name (e.g. `UserSummary`). The importer
  /// (e.g. `client.ts`) will prefix with its module alias (e.g. `types.UserSummary`).
  record Ref(String typeName) implements TsType {

    /// The bare type name; namespace prefixing is the caller's job.
    @Override
    public String render() {
      return typeName;
    }
  }

  /// String-literal type like `"Created"` — the discriminator field on a union arm.
  record StringLiteral(String value) implements TsType {

    /// The value quoted as a TS string literal.
    @Override
    public String render() {
      return "\"%s\"".formatted(value);
    }
  }

  /// `T[]` — parenthesises nullable inner types so `(string | null)[]` parses correctly.
  record Array(TsType element) implements TsType {

    /// `Foo[]`, or `(Foo | null)[]` when the element is nullable.
    @Override
    public String render() {
      return element instanceof Nullable
          ? "(%s)[]".formatted(element.render())
          : "%s[]".formatted(element.render());
    }
  }

  /// `T | null` — used for `Optional<T>` and JSpecify `@Nullable` fields.
  record Nullable(TsType inner) implements TsType {

    /// `Foo | null`.
    @Override
    public String render() {
      return "%s | null".formatted(inner.render());
    }
  }

  /// `Record<string, T>` — only String-keyed maps are supported.
  record MapOf(TsType value) implements TsType {

    /// `Record<string, Foo>`.
    @Override
    public String render() {
      return "Record<string, %s>".formatted(value.render());
    }
  }

  // Common scalar singletons
  Scalar STRING = new Scalar("string");
  Scalar NUMBER = new Scalar("number");
  Scalar BOOLEAN = new Scalar("boolean");

  Scalar TEMPORAL_INSTANT = new Scalar("Temporal.Instant");
  Scalar TEMPORAL_PLAIN_DATE = new Scalar("Temporal.PlainDate");
  Scalar TEMPORAL_PLAIN_TIME = new Scalar("Temporal.PlainTime");
  Scalar TEMPORAL_PLAIN_DATE_TIME = new Scalar("Temporal.PlainDateTime");
  Scalar TEMPORAL_ZONED_DATE_TIME = new Scalar("Temporal.ZonedDateTime");
  Scalar TEMPORAL_DURATION = new Scalar("Temporal.Duration");

  /// Branded TS type defined in `runtime.ts`. Wire-level it's a plain hex string;
  /// the brand keeps it distinct from random strings at the type level.
  Scalar OBJECT_ID = new Scalar("ObjectId");
}
