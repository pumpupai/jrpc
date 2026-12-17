package com.pumpup.jrpc.binding;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import com.pumpup.jrpc.api.AuthContext;
import com.pumpup.jrpc.api.EventEmitter;
import com.pumpup.jrpc.api.ProcedureKind;
import com.pumpup.jrpc.api.SubscriptionContext;
import org.jspecify.annotations.Nullable;

/// Resolved procedure descriptor — bean instance, reflective `Method`, plus the input
/// DTO class for body parsing. Built once at boot by each binding's routing config and
/// captured in the route handler closure.
public record ProcedureHandle(
    String prefix,
    String methodName,
    ProcedureKind kind,
    Object bean,
    Method method,
    Class<?> inputClass) {

  /// `prefix.methodName` — the wire-level dotted name (also the URL suffix).
  public String fullName() {
    return "%s.%s".formatted(prefix, methodName);
  }

  /// Reflectively invoke the procedure method on the bean. Walks declared parameter
  /// types and routes each slot: `AuthContext` / `SubscriptionContext` /
  /// `EventEmitter` get the matching context value from `ctx`; the remaining slot
  /// is the input DTO. Unwraps `InvocationTargetException` so the dispatcher sees
  /// the real cause — `Exception`s rethrown so the dispatcher's catch handles
  /// them, `Error`s rethrown unchecked so JVM-level failures (OOM, etc.) propagate.
  public Object invoke(Object input, CallContext ctx) throws Exception {
    var paramTypes = method.getParameterTypes();
    var args = new @Nullable Object[paramTypes.length];
    for (int i = 0; i < paramTypes.length; i++) {
      args[i] = resolveArg(paramTypes[i], input, ctx);
    }
    try {
      return method.invoke(bean, args);
    } catch (InvocationTargetException ex) {
      var cause = ex.getCause();
      if (cause instanceof Exception inner)
        throw inner;
      if (cause instanceof Error err)
        throw err;
      throw ex;
    }
  }

  /// Pick the right argument for one parameter slot — context types take their
  /// matching context value, everything else is the request input.
  private static @Nullable Object resolveArg(Class<?> paramType, Object input, CallContext ctx) {
    if (AuthContext.class.isAssignableFrom(paramType))
      return ctx.auth();
    if (SubscriptionContext.class.isAssignableFrom(paramType))
      return ctx.subscription();
    if (EventEmitter.class.isAssignableFrom(paramType))
      return ctx.emitter();
    return input;
  }
}
