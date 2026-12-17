## Reference

### Type Mapping

jrpc maps Java types directly to idiomatic TypeScript and Python types at compile time.

| Java | TypeScript | Python | Notes |
|---|---|---|---|
| `String`, `UUID` | `string` | `str` | |
| `org.bson.types.ObjectId` | `ObjectId` (branded `string`) | `ObjectId` (`NewType`) | Use `objectId("...")` in TS when constructing from raw strings |
| `int`, `long`, `float`, `double`, `BigDecimal`, `BigInteger` | `number` | `int` / `float` | |
| `boolean` | `boolean` | `bool` | |
| `Optional<T>`, `@Nullable T` | <code>T &#124; null</code> | <code>T &#124; None</code> | Omitted fields default to `null` / `None` |
| `List<T>`, `Set<T>`, `T[]` | `T[]` | `list[T]` | Omitted collections default to empty |
| `Map<String, V>` | `Record<string, V>` | `dict[str, V]` | Only `String` keys are supported; other key types fail compilation |
| `Instant` | `Temporal.Instant` | `datetime.datetime` | Auto-hydrated in TS |
| `LocalDate` | `Temporal.PlainDate` | `datetime.date` | Auto-hydrated in TS |
| `LocalTime` | `Temporal.PlainTime` | `datetime.time` | Auto-hydrated in TS |
| `LocalDateTime` | `Temporal.PlainDateTime` | `datetime.datetime` | Auto-hydrated in TS |
| `ZonedDateTime` | `Temporal.ZonedDateTime` | `datetime.datetime` | Auto-hydrated in TS (`OffsetDateTime` is not supported) |
| `Duration` | `Temporal.Duration` | `datetime.timedelta` | Auto-hydrated in TS |
| `Period` | `Temporal.Duration` | `str` | Auto-hydrated in TS |
| `byte[]` | `string` (Base64) | `bytes` | |
| `Object` | `unknown` | `Any` | Passthrough JSON |
| `org.bson.Document` | `Record<string, unknown>` | `dict[str, Any]` | Passthrough JSON |
| `enum E { A, B }` | <code>"A" &#124; "B"</code> | `Literal["A", "B"]` | Serialized as enum `name()` |
| `@RpcUnion` sealed interface | Discriminated union on `type` | `msgspec` tagged union on `type` | See [Discriminated Unions](#discriminated-unions-rpcunion) |

In Python, generated `msgspec.Struct` classes keep the Java camelCase field names so no wire renaming is needed. If a field name collides with a Python keyword (such as `from`), codegen appends `_` (`from_`) and maps it with `msgspec.field(name="from")`.

---

### Discriminated Unions (`@RpcUnion`)

Annotate a `sealed interface` with `@RpcUnion` to model algebraic data types (sum types) cleanly across Java, TypeScript, and Python:

```java
@RpcUnion
public sealed interface Notification permits Invite, Mention {}
public record Invite(String orgName) implements Notification {}
public record Mention(String messageId, String author) implements Notification {}
```

On the wire and in generated clients, each variant automatically carries a `type` discriminator matching the record's simple name:

```ts
export type Invite = { type: "Invite"; orgName: string };
export type Mention = { type: "Mention"; messageId: string; author: string };
export type Notification = Invite | Mention;
```

A few rules enforced at compile time:
- Every permitted arm must be a Java `record` (nested sealed sub-interfaces are not supported).
- Arms cannot declare their own `type` field or type parameters.
- Always reference the union via the sealed interface type, not an individual arm record directly.

---

### Procedures & Subscriptions

- **Method requirements:** Endpoint classes must implement `RpcBean` and be annotated with `@RpcEndpoint(prefix = "...", surface = "...")`. Procedure methods must be `public`.
- **Input & output:** Every procedure takes a single input `record`. `@Query` and `@Mutation` return a single output `record`; `@Subscription` returns `void`.
- **Auto-injected parameters:** Add any of the following to a procedure's parameter list and the dispatcher injects them automatically:
  - `AuthContext` — user/org IDs, email, display name, and roles built by your `AuthContextFactory`.
  - `SubscriptionContext` (`@Subscription` only) — exposes `lastEventId()`, populated from the `Last-Event-ID` header on SSE reconnects.
  - `EventEmitter<E>` (`@Subscription` only) — call `emit.send(event)` to push events to the client.

#### How subscriptions behave

- Subscriptions run on a virtual thread, so normal blocking code (waiting on a queue, calling a database, `Thread.sleep`) is completely fine.
- `emit.send(event)` applies backpressure and throws if the client disconnects. When a client drops mid-stream, jrpc interrupts the procedure thread as well so blocked loops unwind cleanly — let `InterruptedException` propagate rather than swallowing it.
- Returning normally from the method closes the SSE stream cleanly (`onClose` on the client). The TypeScript client does not automatically retry after a clean server close; on network errors or reconnects, `@microsoft/fetch-event-source` retries with backoff and fetches a fresh access token on every attempt.

---

### Error Handling

Throw any subclass of the sealed `RpcException` hierarchy to return a structured HTTP error response:

| Exception | HTTP Status | Error Code |
|---|---|---|
| `ValidationException` | `400` | `BAD_REQUEST` |
| `UnauthenticatedException` | `401` | `UNAUTHENTICATED` |
| `PaymentRequiredException` | `402` | `PAYMENT_REQUIRED` |
| `ForbiddenException` | `403` | `FORBIDDEN` |
| `NotFoundException` | `404` | `NOT_FOUND` |
| `ConflictException` | `409` | `CONFLICT` |
| `PayloadTooLargeException` | `413` | `PAYLOAD_TOO_LARGE` |
| `RateLimitedException` | `429` | `RATE_LIMITED` |
| `InternalRpcException` | `500` | `INTERNAL` |
| `UnavailableException` | `503` | `UNAVAILABLE` |
| `TimeoutException` | `504` | `TIMEOUT` |

Malformed JSON, invalid query strings, and failed Jakarta Validation constraints are automatically mapped to `400 BAD_REQUEST`. Standard constraint annotations work directly on input records:

```java
public record CreateTodoInput(
    @NotBlank @Size(max = 120) String title,
    @Min(1) int priority) {}
```

Unhandled exceptions become `500 INTERNAL`.

To keep your domain layer free of transport exceptions, register an `RpcExceptionTranslator` bean that maps your own exception types to `RpcException`s (return `null` to leave an exception unmapped).

All errors are returned as a top-level JSON envelope (not nested under an `error` key):

```json
{
  "code": "NOT_FOUND",
  "message": "Todo not found",
  "requestId": "8f14e45f-ceea-467a-8a36-1b9c0d5e2f10",
  "details": {}
}
```

Both the TypeScript and Python runtimes decode this envelope into a typed `RpcError`.

---

### Wire Protocol

Every procedure is exposed at `/{basePath}/{prefix}.{methodName}`:

- **`@Query`** — `GET /{base}/{prefix}.{method}?input=<URL-encoded JSON>`. If the serialized input exceeds 4 KB (configurable via `querySizeLimit` in `configureRpc`), the TypeScript client automatically falls back to `POST` with a JSON body. The server accepts both `GET` and `POST` for queries.
- **`@Mutation`** — `POST /{base}/{prefix}.{method}` with a JSON body.
- **`@Subscription`** — `POST /{base}/{prefix}.{method}` with a JSON body, returning `Content-Type: text/event-stream`. Each SSE event includes an `id`, and reconnects send `Last-Event-ID`.

#### Standard headers

| Header | Purpose |
|---|---|
| `Authorization: Bearer <token>` | Access token supplied by `getAccessToken` (TS) or `JRPC_TOKEN` (Python) |
| `Content-Type: application/json` | Sent on all `POST` requests |
| `X-Request-Id: <uuid>` | Generated per request and echoed in error envelopes for tracing |
| `Accept: text/event-stream` | Sent on `@Subscription` requests |
| `X-FE-Build-Hash` | Optional response header compared against `buildHash` in TS to trigger `onVersionMismatch` (pass `"dev"` to disable) |

---

### Surfaces & Codegen Configuration

Every `@RpcEndpoint` must declare a `surface` name (there is no default). Surfaces let a single backend expose separate APIs to different clients without mixing their generated types:

1. **Runtime routing:** Map every surface used by your endpoints to a base path under `jrpc.surfaces.<name>` in your app configuration. Boot fails fast if an endpoint references an unconfigured surface.
2. **Client generation:** Pass compiler arguments to `maven-compiler-plugin` to choose which surfaces generate TypeScript or Python clients:
   - `-Ajrpc.ts.<surface>=<path>` — emits `types.ts`, `client.ts`, and `runtime.ts` for `<surface>`.
   - `-Ajrpc.py.<surface>=<path>` — emits `__init__.py`, `types.py`, `client.py`, and `runtime.py` for `<surface>`.

Surfaces without a compiler argument still serve HTTP traffic normally; they simply skip client generation.
