package com.pumpup.jrpc.codegen;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.*;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/// Maps a Java `TypeMirror` to a `(TsType, FieldSchema)` pair. This is the single place
/// holding the Java→TS translation rules.
///
/// User-defined enums and `@Json.Entity` records are pushed to `onDtoFound` so the
/// calling `TypeCollector` can iteratively expand the closure.
class TsTypeMapper {
  private final ProcessingEnvironment env;
  private final Consumer<TypeElement> onDtoFound;
  private final BiConsumer<TypeElement, List<TypeElement>> onUnionFound;

  /// Wires the mapper to its environment and the discovery callbacks (records/enums, and unions).
  TsTypeMapper(ProcessingEnvironment env, Consumer<TypeElement> onDtoFound,
      BiConsumer<TypeElement, List<TypeElement>> onUnionFound) {
    this.env = env;
    this.onDtoFound = onDtoFound;
    this.onUnionFound = onUnionFound;
  }

  /// Map a type, optionally wrapping in `T | null` / `Optional` schemas. Top-level entry
  /// for callers; `nullable` is set when the source field is `Optional<T>`-typed or
  /// JSpecify `@Nullable`-annotated.
  Mapped map(TypeMirror m, boolean nullable, Element source) {
    var base = baseMap(m, source);
    // Don't double-wrap if base already came back nullable (e.g. Optional<Optional<T>>).
    if (!nullable || base.ts() instanceof TsType.Nullable) {
      return base;
    }
    return new Mapped(new TsType.Nullable(base.ts()), new FieldSchema.Optional(base.schema()));
  }

  /// Dispatch on the top-level kind of the type — primitives, arrays, declared types.
  private Mapped baseMap(TypeMirror m, Element source) {
    return switch (m.getKind()) {
      case BOOLEAN -> WellKnownTypes.BOOLEAN;
      case INT, LONG, SHORT, FLOAT, DOUBLE, BYTE -> WellKnownTypes.NUMBER;
      case CHAR -> WellKnownTypes.STRING;
      case ARRAY -> arrayMap((ArrayType) m, source);
      case DECLARED -> declaredMap((DeclaredType) m, source);
      default -> reportAndFallback(source, "Unsupported type kind: %s (%s)".formatted(m.getKind(), m));
    };
  }

  /// `byte[]` is base64-on-the-wire (a JSON string); other arrays become `T[]`.
  private Mapped arrayMap(ArrayType at, Element source) {
    var component = at.getComponentType();
    // byte[] is base64-encoded as a JSON string — passthrough on the wire.
    if (component.getKind() == TypeKind.BYTE) {
      return WellKnownTypes.STRING;
    }
    var inner = baseMap(component, source);
    return new Mapped(new TsType.Array(inner.ts()), new FieldSchema.ArrayOf(inner.schema()));
  }

  /// Resolve a declared (i.e. class/interface/enum/record) type. Walks the well-known
  /// scalar table, the rejected list, common containers, and finally user DTOs.
  private Mapped declaredMap(DeclaredType dt, Element source) {
    var el = (TypeElement) dt.asElement();
    var fqn = el.getQualifiedName().toString();

    // Well-known scalar: passthrough or Temporal — direct table lookup.
    var scalar = WellKnownTypes.SCALARS.get(fqn);
    if (scalar != null) {
      return scalar;
    }

    // Explicit rejection: e.g. OffsetDateTime — surface a focused message and bail.
    var rejection = WellKnownTypes.REJECTED.get(fqn);
    if (rejection != null) {
      return reportAndFallback(source, rejection);
    }

    // Optional<T> — unwrap and re-enter as nullable; never recurses into Optional itself.
    if (fqn.equals(WellKnownTypes.OPTIONAL_FQN)) {
      var arg = dt.getTypeArguments().get(0);
      var inner = baseMap(arg, source);
      return new Mapped(new TsType.Nullable(inner.ts()), new FieldSchema.Optional(inner.schema()));
    }

    // List/Set/Collection/Iterable — single type arg, becomes T[].
    if (WellKnownTypes.COLLECTION_FQNS.contains(fqn)) {
      var arg = dt.getTypeArguments().get(0);
      var inner = baseMap(arg, source);
      return new Mapped(new TsType.Array(inner.ts()), new FieldSchema.ArrayOf(inner.schema()));
    }

    // Map<String, V> — only String keys are supported on the wire.
    if (fqn.equals(WellKnownTypes.MAP_FQN)) {
      return mapTypeMap(dt, source);
    }

    // User enum — emit as a string-literal union. Field schema is a ref so the runtime
    // dispatches via the top-level `__schemas.<EnumName>` lookup, consistent with how
    // record references work.
    if (el.getKind() == ElementKind.ENUM) {
      onDtoFound.accept(el);
      var name = el.getSimpleName().toString();
      return new Mapped(new TsType.Ref(name), new FieldSchema.Ref(name));
    }

    // User record — see requireJsonEntity below for why the check is disabled.
    if (el.getKind() == ElementKind.RECORD) {
      // requireJsonEntity(el, source);  // DISABLED — multi-binding support
      onDtoFound.accept(el);
      var name = el.getSimpleName().toString();
      return new Mapped(new TsType.Ref(name), new FieldSchema.Ref(name));
    }

    // @RpcUnion sealed interface — emit a discriminated union with a `type` discriminator.
    if (el.getKind() == ElementKind.INTERFACE && el.getModifiers().contains(Modifier.SEALED)) {
      if (!isRpcUnion(el)) {
        return reportAndFallback(source,
            "Sealed interface %s must be annotated @RpcUnion to be used over RPC".formatted(fqn));
      }
      return unionMap(el);
    }
    if (isRpcUnion(el)) {
      return reportAndFallback(source,
          "@RpcUnion is only valid on a sealed interface: %s".formatted(fqn));
    }

    // Anything else (plain class, abstract class, parameterized weirdness) — fail.
    return reportAndFallback(source,
        "Unsupported DTO type: %s (kind=%s). Only @Json.Entity records, enums, and well-known scalars are allowed."
            .formatted(fqn, el.getKind()));
  }

  /// Map an `@RpcUnion` sealed interface: validate every arm is a non-generic record, hand the
  /// arms to the collector, and reference the union by its simple name.
  private Mapped unionMap(TypeElement iface) {
    var arms = new ArrayList<TypeElement>();
    for (var permitted : iface.getPermittedSubclasses()) {
      var arm = (TypeElement) ((DeclaredType) permitted).asElement();
      if (arm.getKind() != ElementKind.RECORD) {
        error(arm, "@RpcUnion arm must be a record: %s".formatted(arm.getQualifiedName()));
      } else if (!arm.getTypeParameters().isEmpty()) {
        error(arm, "@RpcUnion arm must not have type parameters: %s".formatted(arm.getQualifiedName()));
      } else {
        arms.add(arm);
      }
    }
    onUnionFound.accept(iface, arms);
    var name = iface.getSimpleName().toString();
    return new Mapped(new TsType.Ref(name), new FieldSchema.Ref(name));
  }

  /// True if `el` carries the `@RpcUnion` marker.
  private static boolean isRpcUnion(TypeElement el) {
    return hasAnnotation(el.getAnnotationMirrors(), WellKnownTypes.RPC_UNION_FQN);
  }

  /// Validate `Map<String, V>` and produce the `Record<string, V>` mapping.
  private Mapped mapTypeMap(DeclaredType dt, Element source) {
    var args = dt.getTypeArguments();
    var keyEl = (TypeElement) ((DeclaredType) args.get(0)).asElement();
    if (!keyEl.getQualifiedName().toString().equals("java.lang.String")) {
      return reportAndFallback(source,
          "Map key must be String, got %s".formatted(keyEl.getQualifiedName()));
    }
    var inner = baseMap(args.get(1), source);
    return new Mapped(new TsType.MapOf(inner.ts()), new FieldSchema.MapOf(inner.schema()));
  }

  /// DISABLED — kept for reactivation when we resolve multi-binding DTO validation.
  ///
  /// Previously this fired on every record DTO and required `@io.helidon.json.binding.Json.Entity`,
  /// because Helidon JSON Binding's APT codegen needs that annotation to emit a converter. With
  /// the framework now shipping multiple bindings the check is no longer right as-is:
  ///
  /// - jrpc-helidon — still needs `@Json.Entity` at runtime. With this check disabled, Helidon's
  ///   own JSON Binding error fires instead at compile time of the consumer module — worse
  ///   message, but still caught before runtime.
  /// - jrpc-spring — Jackson serialises plain records, no annotation required. The old check
  ///   would have failed every Spring DTO at compile time.
  ///
  /// Solutions to revisit:
  ///
  /// 1. `BindingValidator` SPI loaded via `ServiceLoader`. Each binding jar (helidon, spring,
  ///    future quarkus) ships its own validator that knows what DTO annotations its runtime
  ///    needs. Cleanest; allows per-binding error messages.
  /// 2. Classpath auto-detect — enable this check only when `io.helidon.json.binding.Json.Entity`
  ///    is reachable from the APT classpath (`env.getElementUtils().getTypeElement(FQN) != null`).
  ///    One-line probe, no SPI infrastructure.
  /// 3. APT option `-Ajrpc.requireJsonEntity=true|false` — explicit consumer opt-in.
  private void requireJsonEntity(TypeElement el, Element source) {
    var has = hasAnnotation(el.getAnnotationMirrors(), WellKnownTypes.JSON_ENTITY_FQN);
    if (!has) {
      error(source,
          "%s must be annotated with @io.helidon.json.binding.Json.Entity".formatted(el.getQualifiedName()));
    }
  }

  /// Report an error attached to the offending source element and return a string
  /// fallback so compilation can continue and surface other errors in the same round.
  private Mapped reportAndFallback(Element source, String msg) {
    error(source, msg);
    return WellKnownTypes.STRING;
  }

  /// Emit a compile-time error attributed to the offending source element.
  private void error(Element source, String msg) {
    Utils.error(env, source, msg);
  }

  /// True if `element` itself or `type` (TYPE_USE position) carries JSpecify `@Nullable`.
  static boolean isNullable(Element element, TypeMirror type) {
    return hasAnnotation(element.getAnnotationMirrors(), WellKnownTypes.JSPECIFY_NULLABLE_FQN)
        || hasAnnotation(type.getAnnotationMirrors(), WellKnownTypes.JSPECIFY_NULLABLE_FQN);
  }

  /// True if any of `mirrors` is the annotation with fully-qualified name `fqn`.
  private static boolean hasAnnotation(List<? extends AnnotationMirror> mirrors, String fqn) {
    for (var a : mirrors) {
      if (a.getAnnotationType().toString().equals(fqn)) {
        return true;
      }
    }
    return false;
  }

  /// True if `m` is one of the dispatcher's auto-injected context types
  /// (`AuthContext`, `SubscriptionContext`). Used by Processor to skip those
  /// params when picking a procedure's input type.
  static boolean isInjectedContext(TypeMirror m) {
    if (m.getKind() != TypeKind.DECLARED)
      return false;
    var el = (TypeElement) ((DeclaredType) m).asElement();
    return WellKnownTypes.INJECTED_CONTEXT_FQNS.contains(el.getQualifiedName().toString());
  }
}
