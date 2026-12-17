package com.pumpup.jrpc.helidon;

import module java.base;
import lombok.RequiredArgsConstructor;
import lombok.extern.java.Log;
import org.jspecify.annotations.Nullable;

import io.helidon.service.registry.Service;
import io.helidon.webserver.http.HttpFeature;
import io.helidon.webserver.http.HttpRouting;

import com.pumpup.jrpc.api.*;
import com.pumpup.jrpc.binding.ProcedureHandle;

/// Boot-time route registration for all `@RpcEndpoint` beans. Helidon discovers this
/// `HttpFeature` during webserver startup and calls `setup` once, where we walk the
/// injected list of `RpcBean`s and register one route per `@Query`/`@Mutation`/
/// `@Subscription` method.
///
/// Procedure beans are plain `@Service.Singleton` classes implementing the marker
/// interface `RpcBean` and annotated with `@RpcEndpoint(prefix = …, surface = …)`.
@Service.Singleton
@Service.RunLevel(0)
@RequiredArgsConstructor
@Log
public class RpcRouting implements HttpFeature {
  /// Parameter types the dispatcher supplies itself — never come from the wire.
  private static final Set<Class<?>> INJECTED_CONTEXTS = Set.of(AuthContext.class, SubscriptionContext.class,
      EventEmitter.class);

  private final List<RpcBean> beans;
  private final RpcDispatcher dispatcher;
  private final RpcConfig config;

  /// Walk every `RpcBean` and register routes for its procedure methods. Called
  /// once by Helidon during webserver setup.
  @Override
  public void setup(HttpRouting.Builder routing) {
    for (var bean : beans) {
      registerBean(routing, bean);
    }
    log.info(() -> "RPC routing registered %d endpoint bean(s)".formatted(beans.size()));
  }

  /// Read the prefix and surface from `@RpcEndpoint`, then walk declared methods looking for
  /// procedure annotations. Beans missing the annotation are skipped with a warning.
  private void registerBean(HttpRouting.Builder routing, RpcBean bean) {
    var endpointAnno = bean.getClass().getAnnotation(RpcEndpoint.class);
    if (endpointAnno == null) {
      log.warning(() -> "%s implements RpcBean but is not annotated @RpcEndpoint — skipped"
          .formatted(bean.getClass().getName()));
      return;
    }
    var prefix = endpointAnno.prefix();
    var basePath = config.surfaces().get(endpointAnno.surface());
    if (basePath == null) {
      throw new IllegalStateException("RPC surface '%s' has no jrpc.surfaces entry"
          .formatted(endpointAnno.surface()));
    }
    for (var method : bean.getClass().getDeclaredMethods()) {
      var handle = makeHandle(prefix, bean, method);
      if (handle != null)
        registerRoute(routing, basePath, handle);
    }
  }

  /// Build a `ProcedureHandle` if `method` is annotated with one of the procedure
  /// markers AND has a non-injected input parameter, else `null`. The handle
  /// captures everything the dispatcher needs at request time without per-request
  /// reflection.
  ///
  /// Procedure methods are required to be `public` — no `setAccessible` here. The
  /// codegen processor enforces the same shape at compile time.
  private @Nullable ProcedureHandle makeHandle(String prefix, Object bean, Method method) {
    var kindOpt = procedureKind(method);
    if (kindOpt == null)
      return null;
    var inputClassOpt = pickInputClass(method);
    if (inputClassOpt == null) {
      log.warning(() -> "%s.%s is missing a non-injected input parameter — skipped"
          .formatted(bean.getClass().getName(), method.getName()));
      return null;
    }
    return new ProcedureHandle(
        prefix, method.getName(), kindOpt, bean, method, inputClassOpt);
  }

  /// Detect which (single) procedure annotation is on `method`. Empty for
  /// non-procedure methods (which is most of them — getters, helpers, etc.).
  private @Nullable ProcedureKind procedureKind(Method method) {
    if (method.isAnnotationPresent(Query.class))
      return ProcedureKind.QUERY;
    if (method.isAnnotationPresent(Mutation.class))
      return ProcedureKind.MUTATION;
    if (method.isAnnotationPresent(Subscription.class))
      return ProcedureKind.SUBSCRIPTION;
    return null;
  }

  /// First parameter that isn't a dispatcher-injected context is the input DTO.
  /// Matches the codegen processor's convention.
  private @Nullable Class<?> pickInputClass(Method method) {
    return Arrays.stream(method.getParameters())
        .map(Parameter::getType)
        .filter(t -> INJECTED_CONTEXTS.stream().noneMatch(ctx -> ctx.isAssignableFrom(t)))
        .findFirst()
        .orElse(null);
  }

  /// Register HTTP routes for one procedure handle. Query gets GET + POST (body
  /// fallback for oversize inputs); mutation is POST-only; subscription is POST (SSE response).
  private void registerRoute(HttpRouting.Builder routing, String basePath, ProcedureHandle handle) {
    var path = "%s/%s".formatted(basePath, handle.fullName());
    log.fine(() -> "Registering %s %s".formatted(handle.kind(), path));

    switch (handle.kind()) {
      // Query: GET with ?input=, POST fallback for oversize payloads.
      case QUERY -> {
        routing.get(path, (req, res) -> dispatcher.handleQuery(handle, req, res));
        routing.post(path, (req, res) -> dispatcher.handleQuery(handle, req, res));
      }
      // Mutation: POST only — semantic match for state changes.
      case MUTATION -> routing.post(path, (req, res) -> dispatcher.handleMutation(handle, req, res));
      // Subscription: POST with a JSON body, opens an SSE stream.
      case SUBSCRIPTION -> routing.post(path, (req, res) -> dispatcher.handleSubscription(handle, req, res));
    }
  }
}
