package com.pumpup.jrpc.helidon;

import java.io.UncheckedIOException;
import java.util.UUID;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import lombok.extern.java.Log;

import io.helidon.http.HeaderNames;
import io.helidon.http.Method;
import io.helidon.json.binding.JsonBinding;
import io.helidon.service.registry.Service;
import io.helidon.webserver.http.ServerRequest;
import io.helidon.webserver.http.ServerResponse;
import io.helidon.webserver.sse.SseSink;

import com.pumpup.jrpc.api.AuthContext;
import com.pumpup.jrpc.api.RpcException;
import com.pumpup.jrpc.api.SubscriptionContext;
import com.pumpup.jrpc.binding.CallContext;
import com.pumpup.jrpc.binding.ProcedureHandle;
import com.pumpup.jrpc.binding.SubscriptionContextImpl;

/// Per-request dispatcher. Parses the input (URL param, JSON body, or both),
/// builds the call context, invokes the procedure, and serializes the result. All
/// thrown exceptions get mapped via `ExceptionMapper` to the wire envelope.
@Log
@Service.Singleton
@RequiredArgsConstructor
public class RpcDispatcher {
  private static final String REQUEST_ID_HEADER = "X-Request-Id";
  private static final String LAST_EVENT_ID_HEADER = "Last-Event-ID";
  private static final String INPUT_QUERY_PARAM = "input";

  private final RpcConfig config;
  private final AuthContextFactory authContextFactory;
  private final JsonBinding json = JsonBinding.create();

  /// Handle a `@Query` request. Input comes from `?input=<URL-encoded JSON>`, with
  /// POST body as fallback for inputs that exceed the URL size limit.
  void handleQuery(ProcedureHandle handle, ServerRequest req, ServerResponse res) {
    invoke(handle, req, res, this::parseQueryOrBodyInput);
  }

  /// Handle a `@Mutation` request. Input is always the JSON request body.
  void handleMutation(ProcedureHandle handle, ServerRequest req, ServerResponse res) {
    invoke(handle, req, res, this::parseBodyInput);
  }

  /// Handle a `@Subscription` request. Input comes from `?input=`; the procedure
  /// emits events synchronously through an `EventEmitter<E>` parameter and returns
  /// when the stream is complete. We're already on Helidon's request virtual
  /// thread, so blocking calls inside the procedure (`Thread.sleep`, blocking I/O)
  /// are cheap and idiomatic.
  ///
  /// `SubscriptionContext` carries the `Last-Event-ID` HTTP header (set by SSE
  /// clients on reconnect) so procedures can resume from the right point.
  ///
  /// Two error windows: parse errors happen before the sink is opened and can ride
  /// out as a normal RpcError envelope. Errors during emission hit a committed
  /// response — we can only log them; the client sees connection close.
  void handleSubscription(ProcedureHandle handle, ServerRequest req, ServerResponse res) {
    var requestId = requestId(req);
    Object input;
    AuthContext auth;
    SubscriptionContext subscriptionContext;
    try {
      input = parseBodyInput(req, handle.inputClass());
      auth = authContextFactory.from(req);
      subscriptionContext = buildSubscriptionContext(req);
    } catch (Exception ex) {
      sendError(ex, res, requestId);
      return;
    }
    // Try-with-resources: emitter closes (interrupting its keep-alive vthread)
    // before the sink itself closes — declared in that order on purpose.
    try (var sink = res.sink(SseSink.TYPE);
        var emitter = new SseEventEmitter<>(sink, config.sseKeepAliveInterval())) {
      handle.invoke(input, new CallContext(auth, subscriptionContext, emitter));
    } catch (UncheckedIOException ex) {
      // Client navigated away mid-stream — Helidon wraps the socket Broken pipe /
      // Connection reset in UncheckedIOException. Expected teardown, not a fault.
      log.log(Level.FINE, "SSE stream ended (requestId=%s): %s".formatted(requestId, ex.getMessage()));
    } catch (Exception ex) {
      log.log(Level.WARNING, "SSE stream failed (requestId=" + requestId + ")", ex);
    }
  }

  /// Common invocation path for query/mutation — parse, invoke, serialize. Errors
  /// route through `ExceptionMapper` for a consistent wire envelope. Subscription
  /// fields on the context are empty / null since these procedures never declare
  /// them.
  private void invoke(ProcedureHandle handle, ServerRequest req, ServerResponse res, InputParser parser) {
    var requestId = requestId(req);
    try {
      var input = parser.parse(req, handle.inputClass());
      var ctx = new CallContext(authContextFactory.from(req), null, null);
      var result = handle.invoke(input, ctx);
      res.send(result);
    } catch (Exception ex) {
      sendError(ex, res, requestId);
    }
  }

  /// Try `?input=` first; fall back to the request body if absent and the request is
  /// a POST. Errors out on GET requests with no `?input=` param.
  private Object parseQueryOrBodyInput(ServerRequest req, Class<?> inputClass) {
    var inputParam = req.query().first(INPUT_QUERY_PARAM);
    if (inputParam.isPresent()) {
      return deserializeQuery(inputParam.get(), inputClass);
    }
    if (req.prologue().method().equals(Method.POST)) {
      return parseBodyInput(req, inputClass);
    }
    throw new RpcException.ValidationException("Missing 'input' query parameter");
  }

  /// Read the input from the JSON request body via Helidon's media support (which
  /// dispatches to the registered JSON Binding provider for `@Json.Entity` records).
  /// JSON Binding throws an unchecked exception on malformed payloads — convert to a
  /// `ValidationException` so the client gets a 400 envelope instead of a 500.
  private Object parseBodyInput(ServerRequest req, Class<?> inputClass) {
    try {
      return req.content().as(inputClass);
    } catch (RuntimeException ex) {
      throw new RpcException.ValidationException("Invalid request body: " + ex.getMessage());
    }
  }

  /// Wrap `JsonBinding.deserialize` so malformed `?input=` JSON / bad enum values /
  /// missing required fields surface as a 400 envelope rather than the 500/INTERNAL
  /// fallthrough in `ExceptionMapper`.
  private Object deserializeQuery(String inputJson, Class<?> inputClass) {
    try {
      return json.deserialize(inputJson, inputClass);
    } catch (RuntimeException ex) {
      throw new RpcException.ValidationException("Invalid 'input' query JSON: " + ex.getMessage());
    }
  }

  /// Pull `X-Request-Id` from the request headers, generating a fresh UUID if the
  /// client didn't supply one.
  private String requestId(ServerRequest req) {
    return req.headers().first(HeaderNames.create(REQUEST_ID_HEADER))
        .orElseGet(() -> UUID.randomUUID().toString());
  }

  /// Build the per-request `SubscriptionContext` from the `Last-Event-ID` header.
  /// Header absent / blank → `EMPTY` (the common initial-connection case).
  private SubscriptionContext buildSubscriptionContext(ServerRequest req) {
    return SubscriptionContextImpl.of(
        req.headers().first(HeaderNames.create(LAST_EVENT_ID_HEADER)).orElse(null));
  }

  /// Map `ex` to an `RpcError`, set the HTTP status, and write the envelope as JSON.
  /// Wraps in `RpcErrorEntity` so Helidon's `@Json.Entity` codegen handles the wire
  /// — `jrpc-api`'s `RpcError` is plain (no annotation) so it stays binding-agnostic.
  private void sendError(Exception ex, ServerResponse res, String requestId) {
    var error = ExceptionMapper.mapAndStatus(ex, res, requestId);
    res.send(RpcErrorEntity.of(error));
  }

  /// Strategy for parsing the input from a request — varies by procedure kind.
  @FunctionalInterface
  private interface InputParser {
    Object parse(ServerRequest req, Class<?> inputClass);
  }
}
