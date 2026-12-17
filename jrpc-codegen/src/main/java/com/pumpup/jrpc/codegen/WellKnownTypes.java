package com.pumpup.jrpc.codegen;

import java.util.Map;
import java.util.Set;

/// FQN tables for types the codegen recognises: scalars (passthrough or Temporal),
/// container generics it unwraps, and types it explicitly rejects with a clear message.
///
/// Anything not listed here and not a user-declared `@Json.Entity` record / enum /
/// `@RpcUnion` sealed interface causes a compile error.
final class WellKnownTypes {
  private WellKnownTypes() {
  }

  // Common Mapped singletons
  static final Mapped STRING = new Mapped(TsType.STRING, FieldSchema.Scalar.INSTANCE);
  static final Mapped NUMBER = new Mapped(TsType.NUMBER, FieldSchema.Scalar.INSTANCE);
  static final Mapped BOOLEAN = new Mapped(TsType.BOOLEAN, FieldSchema.Scalar.INSTANCE);

  /// Java FQN → (TS type, runtime schema). Used by `TsTypeMapper.declaredMap`.
  static final Map<String, Mapped> SCALARS = Map.ofEntries(
      Map.entry("java.lang.String", STRING),
      Map.entry("java.util.UUID", STRING),

      // Temporal types
      Map.entry("java.time.Instant",
          new Mapped(TsType.TEMPORAL_INSTANT, new FieldSchema.TemporalKind("instant"))),
      Map.entry("java.time.LocalDate",
          new Mapped(TsType.TEMPORAL_PLAIN_DATE, new FieldSchema.TemporalKind("plainDate"))),
      Map.entry("java.time.LocalTime",
          new Mapped(TsType.TEMPORAL_PLAIN_TIME, new FieldSchema.TemporalKind("plainTime"))),
      Map.entry("java.time.LocalDateTime",
          new Mapped(TsType.TEMPORAL_PLAIN_DATE_TIME, new FieldSchema.TemporalKind("plainDateTime"))),
      Map.entry("java.time.ZonedDateTime",
          new Mapped(TsType.TEMPORAL_ZONED_DATE_TIME, new FieldSchema.TemporalKind("zonedDateTime"))),
      Map.entry("java.time.Duration",
          new Mapped(TsType.TEMPORAL_DURATION, new FieldSchema.TemporalKind("duration"))),
      Map.entry("java.time.Period",
          new Mapped(TsType.TEMPORAL_DURATION, new FieldSchema.TemporalKind("period"))),

      // Boxed numerics
      Map.entry("java.lang.Integer", NUMBER),
      Map.entry("java.lang.Long", NUMBER),
      Map.entry("java.lang.Short", NUMBER),
      Map.entry("java.lang.Byte", NUMBER),
      Map.entry("java.lang.Float", NUMBER),
      Map.entry("java.lang.Double", NUMBER),
      Map.entry("java.math.BigDecimal", NUMBER),
      Map.entry("java.math.BigInteger", NUMBER),
      Map.entry("java.util.concurrent.atomic.AtomicInteger", NUMBER),
      Map.entry("java.util.concurrent.atomic.AtomicLong", NUMBER),

      Map.entry("java.lang.Boolean", BOOLEAN),
      Map.entry("java.lang.Character", STRING),

      // Mongo ObjectId — wire is hex string; FE sees a branded type (defined in runtime.ts).
      Map.entry("org.bson.types.ObjectId",
          new Mapped(TsType.OBJECT_ID, FieldSchema.Scalar.INSTANCE)),

      // Freeform bags — `Object` is `unknown` to the FE; a BSON Document is a string-keyed bag of them.
      // Both hydration passthrough: the runtime never descends into them.
      Map.entry("java.lang.Object",
          new Mapped(new TsType.Scalar("unknown"), FieldSchema.Scalar.INSTANCE)),
      Map.entry("org.bson.Document",
          new Mapped(new TsType.MapOf(new TsType.Scalar("unknown")),
              new FieldSchema.MapOf(FieldSchema.Scalar.INSTANCE))));

  /// Types we explicitly reject — dispatcher provides a focused error message.
  static final Map<String, String> REJECTED = Map.of(
      "java.time.OffsetDateTime",
      "java.time.OffsetDateTime is not supported — use java.time.Instant (lossy of offset) "
          + "or java.time.ZonedDateTime (full info)");

  static final Set<String> COLLECTION_FQNS = Set.of(
      "java.util.List",
      "java.util.Set",
      "java.util.SequencedSet",
      "java.util.Collection",
      "java.lang.Iterable");

  static final String OPTIONAL_FQN = "java.util.Optional";
  static final String MAP_FQN = "java.util.Map";

  // Annotation FQNs
  static final String JSON_ENTITY_FQN = "io.helidon.json.binding.Json.Entity";
  static final String JSON_POLYMORPHIC_FQN = "io.helidon.json.binding.Json.Polymorphic";
  static final String JSPECIFY_NULLABLE_FQN = "org.jspecify.annotations.Nullable";

  /// `@RpcUnion` — marks a sealed interface as an RPC sum type (record arms, `type` discriminator).
  static final String RPC_UNION_FQN = "com.pumpup.jrpc.api.RpcUnion";

  /// `EventEmitter<E>` — used to detect the event type of `@Subscription`
  /// procedures (which return `void` and emit through the parameter).
  static final String EVENT_EMITTER_FQN = "com.pumpup.jrpc.api.EventEmitter";

  /// FQNs of types the dispatcher auto-injects into procedure methods. Skipped
  /// during input-type resolution so codegen ignores them as DTO sources.
  static final String AUTH_CONTEXT_FQN = "com.pumpup.jrpc.api.AuthContext";
  static final String SUBSCRIPTION_CONTEXT_FQN = "com.pumpup.jrpc.api.SubscriptionContext";

  static final Set<String> INJECTED_CONTEXT_FQNS = Set.of(AUTH_CONTEXT_FQN, SUBSCRIPTION_CONTEXT_FQN,
      EVENT_EMITTER_FQN);

  /// `RpcBean` — every `@RpcEndpoint` class must implement this marker so the
  /// Helidon adapter discovers it via `List<RpcBean>` injection at boot.
  static final String RPC_BEAN_FQN = "com.pumpup.jrpc.api.RpcBean";
}
