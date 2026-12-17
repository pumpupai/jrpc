package com.pumpup.jrpc.spring;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import jakarta.validation.Validator;
import tools.jackson.databind.ObjectMapper;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import com.pumpup.jrpc.api.AuthContext;
import com.pumpup.jrpc.api.RpcException;
import com.pumpup.jrpc.api.RpcExceptionTranslator;
import com.pumpup.jrpc.api.SubscriptionContext;
import com.pumpup.jrpc.binding.CallContext;
import com.pumpup.jrpc.binding.ProcedureHandle;
import com.pumpup.jrpc.binding.SubscriptionContextImpl;

/// Per-request dispatcher. Parses the input (URL param, JSON body, or both),
/// builds the call context, invokes the procedure, and serialises the result
/// via Jackson. All thrown exceptions get mapped via `ExceptionMapper`.
@Slf4j
@Component
@RequiredArgsConstructor
public class RpcDispatcher {
  private static final String REQUEST_ID_HEADER = "X-Request-Id";
  private static final String LAST_EVENT_ID_HEADER = "Last-Event-ID";
  private static final String INPUT_QUERY_PARAM = "input";

  private final RpcConfigProperties config;
  private final AuthContextFactory authContextFactory;
  private final ObjectMapper objectMapper;
  private final Validator validator;
  private final RpcExceptionTranslator exceptionTranslator;

  /// `{ field, message }` pair per violation — serialised under `RpcError.details`.
  public record Violation(String field, String message) {
  }

  /// Handle a `@Query` request. Input comes from `?input=<URL-encoded JSON>`,
  /// with POST body as fallback for inputs that exceed the URL size limit.
  public ServerResponse handleQuery(ProcedureHandle handle, ServerRequest req) {
    return invoke(handle, req, this::parseQueryOrBodyInput);
  }

  /// Handle a `@Mutation` request. Input is always the JSON request body.
  public ServerResponse handleMutation(ProcedureHandle handle, ServerRequest req) {
    return invoke(handle, req, this::parseBodyInput);
  }

  /// Handle a `@Subscription` request. Input is the JSON request body; the procedure
  /// emits events synchronously through an `EventEmitter<E>` parameter and
  /// returns when the stream is complete.
  ///
  /// `ServerResponse.sse(consumer)` invokes the consumer on the request handler
  /// thread (which is a virtual thread with `spring.threads.virtual.enabled`).
  /// `SecurityContextHolder` is already populated by the JWT filter chain, so
  /// blocking calls and Mongo queries inside the procedure body remain idiomatic.
  ///
  /// Two error windows: parse errors happen before the SSE stream is opened and
  /// ride out as a normal `RpcError` envelope. Errors during emission hit a
  /// committed response — we can only log them; the client sees connection close.
  public ServerResponse handleSubscription(ProcedureHandle handle, ServerRequest req) {
    var requestId = requestId(req);
    Object input;
    AuthContext auth;
    SubscriptionContext subCtx;
    try {
      input = parseBodyInput(req, handle.inputClass());
      validateInput(input);
      auth = authContextFactory.from(req);
      subCtx = buildSubscriptionContext(req);
    } catch (Exception ex) {
      var mapped = translate(ex);
      logFailure(handle, requestId, mapped);
      return ExceptionMapper.toResponse(mapped, requestId);
    }

    return ServerResponse.sse(sse -> {
      try (var ev = new SseEventEmitter<>(sse, config.sseKeepAliveInterval())) {
        handle.invoke(input, new CallContext(auth, subCtx, ev));
      } catch (InterruptedException ex) {
        // shutdown or a failed keep-alive unparks the procedure — a normal end of stream, not a failure; the client
        // reconnects. sse.error would hand it to Spring to render, which can't happen on a committed stream.
        log.debug("SSE stream closed on interrupt (requestId={})", requestId);
      } catch (Exception ex) {
        log.debug("SSE stream ended (requestId={}): {}", requestId, ex.getMessage());
        sse.error(ex);
        return;
      }
      // the emitter is closed by now, so no keep-alive can tick (and interrupt this thread) after completion
      sse.complete();
    });
  }

  /// Common invocation path for query/mutation — parse, invoke, serialise.
  /// Errors route through `ExceptionMapper` for a consistent wire envelope.
  private ServerResponse invoke(ProcedureHandle handle, ServerRequest req, InputParser parser) {
    var requestId = requestId(req);
    try {
      var input = parser.parse(req, handle.inputClass());
      validateInput(input);
      var ctx = new CallContext(authContextFactory.from(req), null, null);
      var result = handle.invoke(input, ctx);
      return ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).body(result);
    } catch (Exception ex) {
      var mapped = translate(ex);
      logFailure(handle, requestId, mapped);
      return ExceptionMapper.toResponse(mapped, requestId);
    }
  }

  /// Give the consumer's translator a shot at non-RPC exceptions before the 500 fallback;
  /// `RpcException`s pass through untouched.
  private Exception translate(Exception ex) {
    return switch (ex) {
      case RpcException _ -> ex;
      default -> Objects.requireNonNullElse(exceptionTranslator.translate(ex), ex);
    };
  }

  /// Log RPC failures so they surface in the server log alongside the client-visible envelope.
  /// Validation / not-found errors log at debug (expected client mistakes); everything else at error.
  private void logFailure(ProcedureHandle handle, String requestId, Exception ex) {
    if (ex instanceof RpcException) {
      log.debug("RPC {} failed (requestId={}): {}", handle.fullName(), requestId, ex.getMessage());
    } else {
      log.error("RPC {} failed unexpectedly (requestId={})", handle.fullName(), requestId, ex);
    }
  }

  /// Try `?input=` first; fall back to the request body if absent and the
  /// request is a POST. Errors out on GET requests with no `?input=` param.
  private Object parseQueryOrBodyInput(ServerRequest req, Class<?> inputClass) {
    var inputParam = readInputParam(req);
    if (inputParam.isPresent()) {
      return deserializeQuery(inputParam.get(), inputClass);
    }
    if (req.method() == HttpMethod.POST) {
      return parseBodyInput(req, inputClass);
    }
    throw new RpcException.ValidationException("Missing 'input' query parameter");
  }

  /// Read `?input=`. A query string the servlet container refuses to parse is the caller's mistake — a 400,
  /// not the 500 fallback.
  private Optional<String> readInputParam(ServerRequest req) {
    try {
      return req.param(INPUT_QUERY_PARAM);
    } catch (IllegalStateException ex) {
      // Servlet 6.1 `getParameter` contract: parameter parsing failed (Tomcat's InvalidParameterException, e.g. `?=`)
      throw new RpcException.ValidationException("Invalid query string: %s".formatted(ex.getMessage()));
    }
  }

  /// Read the input from the JSON request body via Spring's `MappingJackson2HttpMessageConverter`.
  /// Jackson errors and literal-`null` payloads both surface as a 400 envelope.
  private Object parseBodyInput(ServerRequest req, Class<?> inputClass) {
    try {
      var in = req.body(inputClass);
      return Objects.requireNonNull(in, "body must not be null");
    } catch (Exception ex) {
      throw new RpcException.ValidationException("Invalid request body: " + ex.getMessage());
    }
  }

  /// Wrap Jackson deserialisation so malformed `?input=` JSON / bad enum values /
  /// missing required fields / literal-`null` payloads all surface as 400.
  private Object deserializeQuery(String inputJson, Class<?> inputClass) {
    try {
      var in = objectMapper.readValue(inputJson, inputClass);
      return Objects.requireNonNull(in, "input must not be null");
    } catch (Exception ex) {
      throw new RpcException.ValidationException("Invalid 'input' query JSON: " + ex.getMessage());
    }
  }

  /// Run Jakarta bean validation on the deserialised input. Violations become a
  /// `ValidationException` whose `details` is a sorted list of `{field, message}`.
  private void validateInput(Object input) {
    var violations = validator.validate(input);
    if (violations.isEmpty())
      return;
    var details = violations.stream()
        .map(v -> new Violation(v.getPropertyPath().toString(), v.getMessage()))
        .sorted(Comparator.comparing(Violation::field).thenComparing(Violation::message))
        .toList();
    throw new RpcException.ValidationException("Validation failed", details);
  }

  /// Pull `X-Request-Id` from the request headers, generating a fresh UUID if
  /// the client didn't supply one.
  private String requestId(ServerRequest req) {
    var values = req.headers().header(REQUEST_ID_HEADER);
    return values.isEmpty() ? UUID.randomUUID().toString() : values.getFirst();
  }

  /// Build the per-request `SubscriptionContext` from the `Last-Event-ID` header.
  /// Header absent / blank → `EMPTY` (the common initial-connection case).
  private SubscriptionContext buildSubscriptionContext(ServerRequest req) {
    var values = req.headers().header(LAST_EVENT_ID_HEADER);
    return SubscriptionContextImpl.of(values.isEmpty() ? null : values.getFirst());
  }

  /// Strategy for parsing the input from a request — varies by procedure kind.
  @FunctionalInterface
  private interface InputParser {
    Object parse(ServerRequest req, Class<?> inputClass);
  }
}
