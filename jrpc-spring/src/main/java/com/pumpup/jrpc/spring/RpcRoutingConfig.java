package com.pumpup.jrpc.spring;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.java.Log;
import org.jspecify.annotations.Nullable;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.ClassUtils;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import com.pumpup.jrpc.api.AuthContext;
import com.pumpup.jrpc.api.EventEmitter;
import com.pumpup.jrpc.api.Mutation;
import com.pumpup.jrpc.api.ProcedureKind;
import com.pumpup.jrpc.api.Query;
import com.pumpup.jrpc.api.RpcBean;
import com.pumpup.jrpc.api.RpcEndpoint;
import com.pumpup.jrpc.api.Subscription;
import com.pumpup.jrpc.api.SubscriptionContext;
import com.pumpup.jrpc.binding.ProcedureHandle;

/// Boot-time route registration for all `@RpcEndpoint` beans. Spring auto-injects
/// every `RpcBean` here; we walk each bean's procedure methods and register one
/// route per `@Query`/`@Mutation`/`@Subscription` against a single composed
/// `RouterFunction`. Multiple beans sharing the same prefix are fine — route
/// keys are `{prefix}.{method}`.
@Log
@Configuration
@RequiredArgsConstructor
@EnableConfigurationProperties(RpcConfigProperties.class)
public class RpcRoutingConfig {
  /// Parameter types the dispatcher supplies itself — never come from the wire.
  private static final Set<Class<?>> INJECTED_CONTEXTS = Set.of(AuthContext.class, SubscriptionContext.class,
      EventEmitter.class);

  private final List<RpcBean> beans;
  private final RpcDispatcher dispatcher;
  private final RpcConfigProperties config;

  @Bean
  public RouterFunction<ServerResponse> rpcRoutes() {
    var builder = RouterFunctions.route();
    var count = 0;
    for (var bean : beans) {
      count += registerBean(builder, bean);
    }
    var registered = count;
    log.info(() -> "RPC routing registered %d procedure(s) across %d bean(s)"
        .formatted(registered, beans.size()));
    return builder.build();
  }

  /// Read the prefix and surface from `@RpcEndpoint`, then walk declared methods looking for
  /// procedure annotations. Beans missing the annotation are skipped with a warning.
  /// Reads off the user class (not the proxy) so a CGLIB-proxied bean — e.g. one carrying
  /// `@PreAuthorize` — still exposes its `@RpcEndpoint`/procedure annotations.
  private int registerBean(RouterFunctions.Builder builder, RpcBean bean) {
    var userClass = ClassUtils.getUserClass(bean);
    var endpointAnno = userClass.getAnnotation(RpcEndpoint.class);
    if (endpointAnno == null) {
      log.warning(() -> "%s implements RpcBean but is not annotated @RpcEndpoint — skipped"
          .formatted(userClass.getName()));
      return 0;
    }
    var prefix = endpointAnno.prefix();
    var basePath = config.basePathOf(endpointAnno.surface());
    var count = 0;
    for (var method : userClass.getDeclaredMethods()) {
      var handle = makeHandle(prefix, bean, method);
      if (handle != null) {
        registerRoute(builder, basePath, handle);
        count++;
      }
    }
    return count;
  }

  /// Build a `ProcedureHandle` if `method` is annotated with one of the procedure
  /// markers AND has a non-injected input parameter, else `null`.
  private @Nullable ProcedureHandle makeHandle(String prefix, Object bean, Method method) {
    var kind = procedureKind(method);
    if (kind == null)
      return null;
    var inputClass = pickInputClass(method);
    if (inputClass == null) {
      log.warning(() -> "%s.%s is missing a non-injected input parameter — skipped"
          .formatted(bean.getClass().getName(), method.getName()));
      return null;
    }
    return new ProcedureHandle(prefix, method.getName(), kind, bean, method, inputClass);
  }

  /// Detect which (single) procedure annotation is on `method`. Null for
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
  private void registerRoute(RouterFunctions.Builder builder, String basePath, ProcedureHandle handle) {
    var path = "%s/%s".formatted(basePath, handle.fullName());
    log.fine(() -> "Registering %s %s".formatted(handle.kind(), path));

    switch (handle.kind()) {
      case QUERY -> {
        builder.GET(path, req -> dispatcher.handleQuery(handle, req));
        builder.POST(path, req -> dispatcher.handleQuery(handle, req));
      }
      case MUTATION -> builder.POST(path, req -> dispatcher.handleMutation(handle, req));
      case SUBSCRIPTION -> builder.POST(path, req -> dispatcher.handleSubscription(handle, req));
    }
  }
}
