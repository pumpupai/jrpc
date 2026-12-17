package com.pumpup.jrpc.codegen;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.*;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;

import com.pumpup.jrpc.api.*;

/// Annotation processor for tRPC-style RPC procedure annotations. Walks
/// `@RpcEndpoint`/`@Query`/`@Mutation`/`@Subscription` during `mvn compile`, collects
/// procedure metadata + transitive DTO closure per surface, and writes a surface's client into
/// the dir of its `jrpc.<ts|py>.<surface>` option (e.g. `-Ajrpc.py.worker=
/// <dir>
/// `).
///
/// A surface with no such option (e.g. compiling the rpc module itself) or no procedures writes nothing.
@SupportedAnnotationTypes({
    "com.pumpup.jrpc.api.RpcEndpoint",
    "com.pumpup.jrpc.api.Query",
    "com.pumpup.jrpc.api.Mutation",
    "com.pumpup.jrpc.api.Subscription"
})
// `jrpc.discriminatorKey` is unused — `@RpcUnion` sealed interfaces ship with a fixed
// `type` discriminator (see `TsTypeMapper`/`TypeCollector`). Kept reserved for a future
// configurable key (which would also need to feed the Spring Jackson introspector).
public class Processor extends AbstractProcessor {
  private static final String OPTION_PREFIX = "jrpc.";

  private final Map<String, Surface> surfaces = new LinkedHashMap<>();
  private final Set<TypeElement> processedEndpoints = new HashSet<>();

  /// The procedures and DTO closure of one `@RpcEndpoint(surface = …)`, and its client dirs.
  private record Surface(TypeCollector collector, List<ProcedureMetadata> procedures,
      @Nullable Path tsDir, @Nullable Path pyDir) {
  }

  /// Every option under `jrpc.`: the output keys name their surface, so they are not fixed.
  @Override
  public Set<String> getSupportedOptions() {
    return processingEnv.getOptions().keySet().stream()
        .filter(k -> k.startsWith(OPTION_PREFIX))
        .collect(Collectors.toSet());
  }

  /// Built for 25 and runs on any newer javac.
  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  /// Multi-round: accumulate procedures from each round; emit on the final round.
  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    if (roundEnv.processingOver()) {
      emit();
      return false;
    }
    for (var e : roundEnv.getElementsAnnotatedWith(RpcEndpoint.class)) {
      if (e.getKind() == ElementKind.CLASS) {
        processEndpoint((TypeElement) e);
      }
    }
    return false;
  }

  /// Walk an `@RpcEndpoint`-annotated class for procedure methods, deduping across
  /// rounds. Enforces that the class also implements `RpcBean` — without that
  /// marker, `RpcRouting` won't see the bean at boot, so codegen would emit a TS
  /// client for routes that never get registered.
  private void processEndpoint(TypeElement t) {
    if (!processedEndpoints.add(t))
      return;
    if (!implementsRpcBean(t)) {
      error(t, "@RpcEndpoint classes must `implements RpcBean` so the dispatcher can discover them at boot");
      return;
    }
    var endpoint = t.getAnnotation(RpcEndpoint.class);
    var surface = surfaces.computeIfAbsent(endpoint.surface(), name -> new Surface(
        new TypeCollector(processingEnv), new ArrayList<>(), outDir("ts", name), outDir("py", name)));
    for (var member : t.getEnclosedElements()) {
      if (member.getKind() == ElementKind.METHOD) {
        processMethod(surface, endpoint, (ExecutableElement) member);
      }
    }
  }

  /// The dir of option `jrpc.<lang>.<surface>`, or `null` when unset.
  private @Nullable Path outDir(String lang, String surface) {
    var dir = processingEnv.getOptions().get("%s%s.%s".formatted(OPTION_PREFIX, lang, surface));
    return dir == null ? null : Paths.get(dir);
  }

  /// True if `t` declares (directly or transitively via supertypes) the `RpcBean`
  /// marker interface.
  private boolean implementsRpcBean(TypeElement t) {
    var rpcBean = processingEnv.getElementUtils().getTypeElement(WellKnownTypes.RPC_BEAN_FQN);
    return switch (rpcBean) {
      case null -> false;
      default -> processingEnv.getTypeUtils().isAssignable(t.asType(), rpcBean.asType());
    };
  }

  /// Identify the procedure kind (if any), pick input/output types, and record a
  /// `ProcedureMetadata` entry. Reports compile errors on bad shapes.
  private void processMethod(Surface surface, RpcEndpoint endpoint, ExecutableElement method) {
    var kind = procedureKind(method);
    if (kind == null)
      return;

    // The Python runtime is request/response only.
    if (kind == ProcedureKind.SUBSCRIPTION && surface.pyDir() != null) {
      error(method, "@Subscription is not supported on '%s', which has a Python client".formatted(endpoint.surface()));
      return;
    }

    // Reflective dispatch in `RpcRouting` no longer uses `setAccessible(true)`; the
    // method has to be `public` for `Method.invoke` to succeed across module boundaries.
    if (!method.getModifiers().contains(Modifier.PUBLIC)) {
      error(method, "RPC procedure methods must be `public`");
      return;
    }

    var inputType = pickInputType(method);
    if (inputType == null) {
      error(method,
          "RPC procedure must have a non-injected input parameter (i.e. not AuthContext / SubscriptionContext)");
      return;
    }
    var outputType = pickOutputType(method, kind);
    if (outputType == null)
      return;

    var collector = surface.collector();
    var inputName = refName(collector.mapAndExpand(inputType, method), method, "Input");
    var outputName = refName(collector.mapAndExpand(outputType, method), method,
        kind == ProcedureKind.SUBSCRIPTION ? "Subscription event" : "Output");
    if (inputName == null || outputName == null)
      return;

    surface.procedures().add(new ProcedureMetadata(
        endpoint.prefix(), method.getSimpleName().toString(), kind, inputName, outputName));
  }

  /// Annotation → procedure-kind mapping table. List (not Stream) because Streams are
  /// single-consumption and `procedureKind` is called once per method.
  private record KindMapping(Class<? extends Annotation> annotation, ProcedureKind kind) {
  }

  private static final List<KindMapping> KINDS = List.of(
      new KindMapping(Query.class, ProcedureKind.QUERY),
      new KindMapping(Mutation.class, ProcedureKind.MUTATION),
      new KindMapping(Subscription.class, ProcedureKind.SUBSCRIPTION));

  /// Detect which (single) procedure annotation is on `method`. Returns `null` if
  /// none; reports an error if more than one.
  private @Nullable ProcedureKind procedureKind(ExecutableElement method) {
    var kinds = KINDS.stream()
        .filter(m -> method.getAnnotation(m.annotation()) != null)
        .map(KindMapping::kind)
        .toList();

    return switch (kinds.size()) {
      case 0 -> null;
      case 1 -> kinds.getFirst();
      default -> {
        error(method, "Procedure can only carry one of @Query, @Mutation, @Subscription");
        yield null;
      }
    };
  }

  /// First parameter that isn't a dispatcher-injected context (`AuthContext`,
  /// `SubscriptionContext`) is the input; injected types never appear on the wire.
  private @Nullable TypeMirror pickInputType(ExecutableElement method) {
    for (var p : method.getParameters()) {
      if (TsTypeMapper.isInjectedContext(p.asType()))
        continue;
      return p.asType();
    }
    return null;
  }

  /// For Query/Mutation: just the return type. For Subscription: the procedure
  /// returns `void` and emits events through an `EventEmitter<E>` parameter — pull
  /// `E` from there. Reports a compile error and returns `null` on bad shapes.
  private @Nullable TypeMirror pickOutputType(ExecutableElement method, ProcedureKind kind) {
    if (kind != ProcedureKind.SUBSCRIPTION)
      return method.getReturnType();

    if (method.getReturnType().getKind() != TypeKind.VOID) {
      error(method, "@Subscription must return void; emit events through the EventEmitter<E> parameter");
      return null;
    }
    var emitter = findEventEmitterParam(method);
    if (emitter == null) {
      error(method, "@Subscription must declare an EventEmitter<E> parameter");
      return null;
    }
    if (emitter.getTypeArguments().isEmpty()) {
      error(method, "EventEmitter parameter must have a type argument");
      return null;
    }
    return emitter.getTypeArguments().getFirst();
  }

  /// Find the `EventEmitter<E>` parameter on `method`, or `null` if absent.
  private @Nullable DeclaredType findEventEmitterParam(ExecutableElement method) {
    for (var p : method.getParameters()) {
      if (p.asType().getKind() != TypeKind.DECLARED)
        continue;
      var dt = (DeclaredType) p.asType();
      var fqn = ((TypeElement) dt.asElement()).getQualifiedName().toString();
      if (fqn.equals(WellKnownTypes.EVENT_EMITTER_FQN))
        return dt;
    }
    return null;
  }

  /// Extract the simple type name when `mapped.ts()` is a `TsType.Ref` — V1 requires
  /// inputs/outputs to be `@Json.Entity` records, which surface as `Ref`. Anything
  /// else gets a focused compile error.
  private @Nullable String refName(Mapped mapped, ExecutableElement source, String label) {
    return switch (mapped.ts()) {
      case TsType.Ref(var name) -> name;
      case TsType.Scalar _,TsType.Array _,TsType.Nullable _,TsType.MapOf _,TsType.StringLiteral _ -> {
        error(source, "%s type must be a @Json.Entity record, got: %s"
            .formatted(label, mapped.ts().render()));
        yield null;
      }
    };
  }

  /// Validate every surface, then write its clients when it has procedures.
  private void emit() {
    for (var surface : surfaces.values()) {
      surface.collector().validateUnions();
      if (surface.procedures().isEmpty())
        continue;
      try {
        if (surface.tsDir() instanceof Path dir)
          emitTs(dir, surface);
        if (surface.pyDir() instanceof Path dir)
          emitPy(dir, surface);
      } catch (IOException ex) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
            "[jrpc-codegen] Failed to write clients: %s".formatted(ex.getMessage()));
      }
    }
  }

  /// Write `types.ts`, `client.ts` and `runtime.ts`.
  private void emitTs(Path outDir, Surface surface) throws IOException {
    var c = surface.collector();
    Files.createDirectories(outDir);
    Files.writeString(outDir.resolve("types.ts"), TsTypeEmitter.emit(c.records(), c.enums(), c.unions()));
    Files.writeString(outDir.resolve("client.ts"), TsClientEmitter.emit(surface.procedures()));
    RuntimeCopier.copy(outDir, "runtime.ts");
    note("Wrote %d procedures to %s".formatted(surface.procedures().size(), outDir));
  }

  /// Write `types.py`, `client.py`, `runtime.py` and the package's `__init__.py`.
  private void emitPy(Path outDir, Surface surface) throws IOException {
    var c = surface.collector();
    Files.createDirectories(outDir);
    Files.writeString(outDir.resolve("__init__.py"), PyClientEmitter.emitInit());
    Files.writeString(outDir.resolve("types.py"), PyTypeEmitter.emit(c.records(), c.enums(), c.unions()));
    Files.writeString(outDir.resolve("client.py"), PyClientEmitter.emit(surface.procedures()));
    RuntimeCopier.copy(outDir, "runtime.py");
    note("Wrote %d Python procedures to %s".formatted(surface.procedures().size(), outDir));
  }

  /// Emit a build note.
  private void note(String msg) {
    processingEnv.getMessager().printMessage(Diagnostic.Kind.NOTE, "[jrpc-codegen] %s".formatted(msg));
  }

  /// Emit a compile-time error attributed to the offending source element.
  private void error(Element source, String msg) {
    Utils.error(processingEnv, source, msg);
  }
}
