package com.pumpup.jrpc.codegen;

import java.util.*;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;

/// Walks the transitive closure of DTO types reachable from the procedures of one surface.
///
/// Driven externally by `Processor` calling `mapAndExpand` for each procedure's input,
/// output, and (for subscriptions) event type. Each call drains a pending queue: any
/// newly-seen `@Json.Entity` record / enum is captured, and records have their
/// components mapped (which may surface yet more types).
///
/// The result is a stable, deterministic set of `RecordModel`s and `EnumModel`s for
/// the emitters to consume.
class TypeCollector {
  private final ProcessingEnvironment env;
  private final TsTypeMapper mapper;
  private final Set<TypeElement> seen = new LinkedHashSet<>();
  private final Deque<TypeElement> pending = new ArrayDeque<>();
  private final Map<TypeElement, RecordModel> records = new LinkedHashMap<>();
  private final Map<TypeElement, EnumModel> enums = new LinkedHashMap<>();
  private final Map<TypeElement, UnionModel> unions = new LinkedHashMap<>();
  /// Arm records of any union — flagged so `expandRecord` synthesizes the `type` discriminator.
  private final Set<TypeElement> unionArms = new LinkedHashSet<>();
  /// Records referenced by their own concrete type — used to reject standalone union-arm refs.
  private final Set<TypeElement> referencedAsRecord = new LinkedHashSet<>();

  /// Per-record snapshot used by the emitters. `LinkedHashMap` preserves declaration
  /// order so emitted output is stable.
  ///
  /// @param components the record's own components (no synthesized `type`), for the Python emitter
  record RecordModel(
      String simpleName,
      String qualifiedName,
      LinkedHashMap<String, TsType> fieldTypes,
      LinkedHashMap<String, FieldSchema> fieldSchemas,
      List<Component> components) {
  }

  /// One record component, as declared in Java.
  record Component(String name, TypeMirror type, boolean nullable) {
  }

  /// Per-enum snapshot — constants in declaration order.
  record EnumModel(String simpleName, String qualifiedName, List<String> constants) {
  }

  /// Per-union snapshot — the sealed interface name plus its arm simple names (declaration order).
  record UnionModel(String simpleName, String qualifiedName, List<String> variantNames) {
  }

  /// Wire up the mapper with self-callbacks so newly-discovered DTOs / unions land in `pending`.
  TypeCollector(ProcessingEnvironment env) {
    this.env = env;
    this.mapper = new TsTypeMapper(env, this::onDtoFound, this::onUnionFound);
  }

  /// Map a top-level procedure type (input/output/subscription event) and recursively
  /// expand all DTOs it references.
  Mapped mapAndExpand(TypeMirror m, Element source) {
    var top = mapper.map(m, false, source);
    drain();
    return top;
  }

  /// Push a newly-seen DTO onto the pending queue (deduped by `seen`). Records referenced by
  /// their own type are tracked for the standalone-arm check.
  private void onDtoFound(TypeElement t) {
    if (seen.add(t))
      pending.add(t);
    if (t.getKind() == ElementKind.RECORD)
      referencedAsRecord.add(t);
  }

  /// Register a `@RpcUnion` and enqueue its arms for record expansion (flagged so they pick up
  /// the synthesized `type` discriminator). Deduped by the union map.
  private void onUnionFound(TypeElement iface, List<TypeElement> arms) {
    if (unions.containsKey(iface))
      return;
    var variantNames = arms.stream().map(a -> a.getSimpleName().toString()).toList();
    unions.put(iface, new UnionModel(
        iface.getSimpleName().toString(), iface.getQualifiedName().toString(), variantNames));
    for (var arm : arms) {
      unionArms.add(arm);
      if (seen.add(arm))
        pending.add(arm);
    }
  }

  /// Drain the pending queue, expanding records (which may discover more DTOs) and
  /// enums until quiescence.
  private void drain() {
    while (!pending.isEmpty()) {
      expand(pending.poll());
    }
  }

  /// Dispatch on element kind — only records and enums need expansion; other kinds were
  /// rejected at mapping time.
  private void expand(TypeElement t) {
    switch (t.getKind()) {
      case RECORD -> expandRecord(t);
      case ENUM -> expandEnum(t);
      default -> {
        /* rejected at mapping time */ }
    }
  }

  /// Walk a record's components, mapping each (with nullability detection) and capturing the
  /// result for the emitter. Union arms get a synthesized leading `type` discriminator.
  private void expandRecord(TypeElement t) {
    var fieldTypes = new LinkedHashMap<String, TsType>();
    var fieldSchemas = new LinkedHashMap<String, FieldSchema>();
    var components = new ArrayList<Component>();
    var isArm = unionArms.contains(t);
    if (isArm) {
      // Discriminator: a `type: "ArmName"` literal that rides the wire as a passthrough scalar.
      fieldTypes.put("type", new TsType.StringLiteral(t.getSimpleName().toString()));
      fieldSchemas.put("type", FieldSchema.Scalar.INSTANCE);
    }
    for (var c : t.getRecordComponents()) {
      var name = c.getSimpleName().toString();
      if (isArm && name.equals("type")) {
        error(c, "@RpcUnion arm %s must not declare a component named 'type' (reserved for the discriminator)"
            .formatted(t.getQualifiedName()));
        continue;
      }
      var nullable = TsTypeMapper.isNullable(c, c.asType());
      var mapped = mapper.map(c.asType(), nullable, c);
      fieldTypes.put(name, mapped.ts());
      fieldSchemas.put(name, mapped.schema());
      components.add(new Component(name, c.asType(), nullable));
    }
    records.put(t, new RecordModel(
        t.getSimpleName().toString(),
        t.getQualifiedName().toString(),
        fieldTypes,
        fieldSchemas,
        components));
  }

  /// Capture an enum's constant names in declaration order.
  private void expandEnum(TypeElement t) {
    var constants = t.getEnclosedElements().stream()
        .filter(e -> e.getKind() == ElementKind.ENUM_CONSTANT)
        .map(e -> e.getSimpleName().toString())
        .toList();
    enums.put(t, new EnumModel(
        t.getSimpleName().toString(),
        t.getQualifiedName().toString(),
        constants));
  }

  /// All collected records, keyed by their `TypeElement` for stable iteration order.
  Map<TypeElement, RecordModel> records() {
    return records;
  }

  /// All collected enums, keyed by their `TypeElement` for stable iteration order.
  Map<TypeElement, EnumModel> enums() {
    return enums;
  }

  /// All collected unions, keyed by their `TypeElement` for stable iteration order.
  Map<TypeElement, UnionModel> unions() {
    return unions;
  }

  /// Reject any union arm also referenced by its own concrete type — Jackson only writes the
  /// `type` discriminator through the sealed parent, so a standalone arm would lose it.
  void validateUnions() {
    for (var arm : unionArms) {
      if (referencedAsRecord.contains(arm)) {
        error(arm, "@RpcUnion arm %s may not be referenced directly; use its sealed interface"
            .formatted(arm.getQualifiedName()));
      }
    }
  }

  /// Emit a compile-time error attributed to the offending source element.
  private void error(Element source, String msg) {
    Utils.error(env, source, msg);
  }
}
