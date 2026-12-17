package com.pumpup.jrpc.codegen;

import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/// Maps a Java `TypeMirror` to a Python type expression for `types.py`, collecting the imports
/// the rendered expressions need. Renders only: `TsTypeMapper` has already validated the closure.
class PyTypeMapper {
  /// Names the mapped types use from `typing`.
  private final SortedSet<String> typingNames = new TreeSet<>();
  /// True once a mapped type uses `datetime` (imported as `dt`).
  private boolean usesDatetime;
  /// True once a mapped type uses the runtime's `ObjectId`.
  private boolean usesObjectId;

  /// A rendered Python type and the default its field takes when omitted from the input.
  record PyType(String expr, Default fallback) {
  }

  /// The default of an omitted field: none for a required one, else matching the Java wire,
  /// where an omitted nullable is `null` and an omitted collection is empty.
  enum Default {
    REQUIRED,
    NONE,
    LIST,
    DICT
  }

  /// A well-known scalar: its expression and where it comes from.
  private record Scalar(String expr, Source source) {
  }

  /// Where a scalar's name comes from, and so what `types.py` imports for it.
  private enum Source {
    BUILTIN,
    DATETIME,
    TYPING,
    RUNTIME
  }

  private static final Scalar STR = new Scalar("str", Source.BUILTIN);
  private static final Scalar INT = new Scalar("int", Source.BUILTIN);
  private static final Scalar FLOAT = new Scalar("float", Source.BUILTIN);
  private static final Scalar BOOL = new Scalar("bool", Source.BUILTIN);
  private static final Scalar ANY = new Scalar("Any", Source.TYPING);
  // `datetime` comes in as `dt`, so a field named `date` or `time` cannot shadow its own type.
  private static final Scalar DATETIME = new Scalar("dt.datetime", Source.DATETIME);

  /// Java FQN → Python scalar. Mirrors `WellKnownTypes.SCALARS`.
  private static final Map<String, Scalar> SCALARS = Map.ofEntries(
      Map.entry("java.lang.String", STR),
      Map.entry("java.util.UUID", STR),
      Map.entry("java.lang.Character", STR),
      Map.entry("org.bson.types.ObjectId", new Scalar("ObjectId", Source.RUNTIME)),
      Map.entry("java.time.Period", STR),

      Map.entry("java.lang.Integer", INT),
      Map.entry("java.lang.Long", INT),
      Map.entry("java.lang.Short", INT),
      Map.entry("java.lang.Byte", INT),
      Map.entry("java.math.BigInteger", INT),
      Map.entry("java.util.concurrent.atomic.AtomicInteger", INT),
      Map.entry("java.util.concurrent.atomic.AtomicLong", INT),
      Map.entry("java.lang.Float", FLOAT),
      Map.entry("java.lang.Double", FLOAT),
      Map.entry("java.math.BigDecimal", FLOAT),
      Map.entry("java.lang.Boolean", BOOL),

      Map.entry("java.time.Instant", DATETIME),
      Map.entry("java.time.ZonedDateTime", DATETIME),
      Map.entry("java.time.LocalDateTime", DATETIME),
      Map.entry("java.time.LocalDate", new Scalar("dt.date", Source.DATETIME)),
      Map.entry("java.time.LocalTime", new Scalar("dt.time", Source.DATETIME)),
      Map.entry("java.time.Duration", new Scalar("dt.timedelta", Source.DATETIME)),

      Map.entry("java.lang.Object", ANY),
      Map.entry("org.bson.Document", new Scalar("dict[str, Any]", Source.TYPING)));

  /// Map a record component's type; `nullable` is its JSpecify `@Nullable`.
  PyType map(TypeMirror m, boolean nullable) {
    var base = baseMap(m);
    return nullable && base.fallback() != Default.NONE
        ? new PyType("%s | None".formatted(base.expr()), Default.NONE)
        : base;
  }

  /// Dispatch on the top-level kind of the type — primitives, arrays, declared types.
  private PyType baseMap(TypeMirror m) {
    return switch (m.getKind()) {
      case BOOLEAN -> required("bool");
      case INT, LONG, SHORT, BYTE -> required("int");
      case FLOAT, DOUBLE -> required("float");
      case CHAR -> required("str");
      case ARRAY -> arrayMap((ArrayType) m);
      case DECLARED -> declaredMap((DeclaredType) m);
      default -> required(addImport(ANY));
    };
  }

  /// `byte[]` is `bytes` (base64 on the wire, as msgspec encodes it); other arrays become lists.
  private PyType arrayMap(ArrayType at) {
    var component = at.getComponentType();
    if (component.getKind() == TypeKind.BYTE)
      return required("bytes");
    var inner = baseMap(component);
    return new PyType("list[%s]".formatted(inner.expr()), Default.LIST);
  }

  /// Resolve a declared type: scalars, containers, then the collected records, enums and unions.
  private PyType declaredMap(DeclaredType dt) {
    var el = (TypeElement) dt.asElement();
    var fqn = el.getQualifiedName().toString();
    var args = dt.getTypeArguments();

    if (SCALARS.get(fqn) instanceof Scalar s) {
      var expr = addImport(s);
      // a Document is a map on the wire, so an omitted one is empty, as a map's is
      return fqn.equals("org.bson.Document") ? new PyType(expr, Default.DICT) : required(expr);
    }
    if (fqn.equals(WellKnownTypes.OPTIONAL_FQN)) {
      var inner = baseMap(args.getFirst());
      return new PyType("%s | None".formatted(inner.expr()), Default.NONE);
    }
    if (WellKnownTypes.COLLECTION_FQNS.contains(fqn)) {
      var inner = baseMap(args.getFirst());
      return new PyType("list[%s]".formatted(inner.expr()), Default.LIST);
    }
    if (fqn.equals(WellKnownTypes.MAP_FQN)) {
      var value = baseMap(args.get(1));
      return new PyType("dict[str, %s]".formatted(value.expr()), Default.DICT);
    }
    // Record, enum or @RpcUnion: a name defined in the same `types.py`.
    return switch (el.getKind()) {
      case RECORD, ENUM, INTERFACE -> required(el.getSimpleName().toString());
      default -> required(addImport(ANY));
    };
  }

  /// Record the scalar's import and return its expression.
  private String addImport(Scalar s) {
    switch (s.source()) {
      case BUILTIN -> {
      }
      case DATETIME -> usesDatetime = true;
      // Only `Any` comes from `typing` today.
      case TYPING -> typingNames.add("Any");
      case RUNTIME -> usesObjectId = true;
    }
    return s.expr();
  }

  /// A type with no default.
  private static PyType required(String expr) {
    return new PyType(expr, Default.REQUIRED);
  }

  SortedSet<String> typingNames() {
    return typingNames;
  }

  boolean usesDatetime() {
    return usesDatetime;
  }

  boolean usesObjectId() {
    return usesObjectId;
  }

  /* Python names */

  private static final Set<String> KEYWORDS = Set.of(
      "False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "continue",
      "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in",
      "is", "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try", "while", "with", "yield");

  /// The Python identifier for a Java name: the name itself, with `_` after a keyword.
  static String toPyName(String javaName) {
    return KEYWORDS.contains(javaName) ? "%s_".formatted(javaName) : javaName;
  }

  /// The PascalCase class name for a camelCase prefix (`todoList` → `TodoList`).
  static String toPascalCase(String prefix) {
    return "%s%s".formatted(Character.toUpperCase(prefix.charAt(0)), prefix.substring(1));
  }
}
