---
---

# jrpc

**End-to-end typesafe RPC for modern Java backends.**

jrpc brings the [tRPC](https://trpc.io/) developer experience to Java. Write endpoints as plain Java methods using records and sealed interfaces, run `mvn compile`, and get a fully typed TypeScript client (with TanStack Query hooks) and Python client — without OpenAPI YAML, Swagger annotations, or Jackson boilerplate.

Inspired by [tRPC](https://trpc.io/) and [Vaadin Hilla](https://vaadin.com/hilla), and battle-tested in production at [Pump Up](https://pumpup.com) for over a year.

## Why jrpc?

- **One source of truth.** Your Java records, enums, and sealed interfaces (`@RpcUnion`) directly drive the generated TypeScript and Python types at compile time.
- **Built for modern Java.** Designed around Java 25, records, pattern matching, and virtual threads — not legacy POJOs.
- **Real date and time types.** Java `Instant`, `LocalDate`, `LocalTime`, `Duration`, and more are automatically hydrated into native `Temporal` objects in TypeScript (and `datetime` in Python).
- **TanStack Query out of the box.** Every procedure generates React hooks (`useQuery`, `useMutation`, `useSubscription`), cache invalidation helpers, and imperative methods.
- **Inspectable over the wire.** Everything travels as plain HTTP/JSON (and Server-Sent Events for subscriptions), so you can inspect every call in Chrome DevTools or hit it with `curl`.

---

## Quick Start (Spring Boot)

jrpc supports **Spring MVC** (`jrpc-spring`, with Spring Boot auto-configuration) and **Helidon SE** (`jrpc-helidon`). The walkthrough below uses Spring Boot.

### 1. Add the Maven dependencies

All artifacts are published to Maven Central under `com.pumpup`:

```mermaid
flowchart LR
  spring[jrpc-spring] --> api[jrpc-api]
  helidon[jrpc-helidon] --> api
  codegen[jrpc-codegen] --> api
  codegen -. generates .-> ts[TypeScript client]
  codegen -. generates .-> py[Python client]
```

| Artifact | Purpose |
|---|---|
| `jrpc-api` | Annotations (`@RpcEndpoint`, `@Query`, `@Mutation`, `@Subscription`, `@RpcUnion`), exceptions, and `AuthContext` |
| `jrpc-spring` | Spring MVC dispatcher and Spring Boot auto-configuration |
| `jrpc-helidon` | Helidon SE server binding (alternative to `jrpc-spring`) |
| `jrpc-codegen` | Compile-time annotation processor that emits your TypeScript and Python clients |

Add `jrpc-api` and `jrpc-spring` to your `<dependencies>`, and put `jrpc-codegen` on your `maven-compiler-plugin` annotation processor path:

```xml
<properties>
  <jrpc.version>0.1.1</jrpc.version>
</properties>

<dependencies>
  <dependency>
    <groupId>com.pumpup</groupId>
    <artifactId>jrpc-api</artifactId>
    <version>${jrpc.version}</version>
  </dependency>
  <dependency>
    <groupId>com.pumpup</groupId>
    <artifactId>jrpc-spring</artifactId>
    <version>${jrpc.version}</version>
  </dependency>
</dependencies>

<build>
  <plugins>
    <plugin>
      <artifactId>maven-compiler-plugin</artifactId>
      <configuration>
        <compilerArgs>
          <!-- Tell jrpc where to write generated clients for each surface -->
          <arg>-Ajrpc.ts.web=${project.basedir}/../web/src/rpc/generated</arg>
          <arg>-Ajrpc.py.worker=${project.basedir}/../worker/myapp/_rpc</arg>
        </compilerArgs>
        <annotationProcessorPaths>
          <path>
            <groupId>com.pumpup</groupId>
            <artifactId>jrpc-codegen</artifactId>
            <version>${jrpc.version}</version>
          </path>
        </annotationProcessorPaths>
      </configuration>
    </plugin>
  </plugins>
</build>
```

### 2. Configure surfaces and authentication

Every endpoint belongs to a **surface** (for example, `web` for your frontend and `worker` for an internal Python service). Map each surface to a base URL path in `application.yml`:

```yaml
jrpc:
  surfaces:
    web: /rpc
    worker: /worker-rpc
  sse-keep-alive-interval: PT15S # optional, defaults to 15s
```

Next, register an `AuthContextFactory` bean so jrpc knows how to build an `AuthContext` for incoming requests (typically from Spring Security's `SecurityContextHolder`):

```java
@Component
public class AppAuthContextFactory implements AuthContextFactory {
  @Override
  public AuthContext from(ServerRequest req) {
    // Read claims / principal from SecurityContextHolder and return your AuthContext
  }
}
```

If your domain layer throws its own exceptions, you can also register an optional `RpcExceptionTranslator` bean to map them to typed `RpcException`s without coupling your domain code to HTTP.

### 3. Write an endpoint

An endpoint is a Spring bean that implements `RpcBean` and is annotated with `@RpcEndpoint`. Each procedure is a `public` method annotated with `@Query`, `@Mutation`, or `@Subscription`.

```java
@Service
@RpcEndpoint(prefix = "demo", surface = "web")
public class DemoEndpoint implements RpcBean {
  public record HelloInput(String name) {}
  public record HelloOutput(String greeting, Instant at) {}

  public record EchoInput(String message, @Nullable String tag) {}
  public record EchoOutput(String message) {}

  public record TickerInput() {}
  public record TickerEvent(long seq, Instant at) {}

  @Query
  public HelloOutput hello(HelloInput in, AuthContext auth) {
    return new HelloOutput("Hello, " + in.name() + "!", Instant.now());
  }

  @Mutation
  public EchoOutput echo(EchoInput in) {
    return new EchoOutput(in.message());
  }

  @Subscription
  public void ticker(TickerInput in, SubscriptionContext sse, EventEmitter<TickerEvent> emit)
      throws InterruptedException {
    for (long i = 1; i <= 10; i++) {
      emit.send(new TickerEvent(i, Instant.now()));
      Thread.sleep(Duration.ofSeconds(1));
    }
  }
}
```

- **No Jackson annotations needed.** Plain Java records serialize with camelCase field names, and enums serialize as their `name()`.
- **Automatic parameter injection.** Declare `AuthContext` on any procedure, or `SubscriptionContext` and `EventEmitter<E>` on a `@Subscription`, and jrpc injects them for you.
- **Predictable routes.** Each procedure is mounted at `/{base}/{prefix}.{method}` — for example, `GET /rpc/demo.hello?input=...`.

Run `mvn compile` and jrpc will emit your typed clients automatically.

### Using Helidon SE instead of Spring?

Swap `jrpc-spring` for `jrpc-helidon` (and add `helidon-webserver-sse` if you use `@Subscription`). Everything else works the same, with three Helidon-specific conventions:

- Annotate endpoint beans with `@Service.Singleton` instead of `@Service`, and provide a `com.pumpup.jrpc.helidon.AuthContextFactory` singleton.
- Annotate your input/output records with `@Json.Entity` in an `opens` package for Helidon JSON Binding.
- Configure `jrpc.surfaces` in `application.conf` (or `application.yaml`) using the same surface-to-path mapping.

---

## Using the TypeScript Client

Compiling your Java project writes `types.ts`, `client.ts`, and `runtime.ts` into your configured TypeScript output directory.

### Install peer dependencies

```sh
npm install @tanstack/react-query react @microsoft/fetch-event-source
```

jrpc hydrates Java date and time types into native `Temporal` objects. Enable TypeScript 6.0's `esnext` lib (`"lib": ["esnext", "dom"]` in `tsconfig.json`), and if you support browsers without native `Temporal` (such as older Safari), load [temporal-polyfill](https://github.com/fullcalendar/temporal-polyfill) once at startup:

```ts
if (!("Temporal" in globalThis)) {
  await import("temporal-polyfill/global");
}
```

### Configure the runtime once at app boot

Call `configureRpc(...)` before rendering components or making RPC calls:

```ts
import { configureRpc } from "./rpc/generated/runtime";

configureRpc({
  baseUrl: "/rpc",
  queryClient,
  getAccessToken: () => auth.getAccessToken(),
  buildHash: BUILD_HASH, // pass "dev" locally to disable build-hash drift checks
  onAuthFailure: () => auth.signIn(),
  onError: (err) => console.error(err.code, err.message, err.requestId),
  onVersionMismatch: () => showRefreshBanner(),
});
```

### Call procedures from React (or anywhere else)

Every generated procedure exposes both React hooks and imperative methods:

```tsx
import { rpc } from "./rpc/generated/client";

// Queries: useQuery (React hook), query (imperative), invalidate (cache helper)
const { data, error } = rpc.demo.hello.useQuery({ name: "world" });
await rpc.demo.hello.invalidate(); // or invalidate({ name: "world" })

// Mutations: useMutation (React hook) and mutate (imperative)
const echo = rpc.demo.echo.useMutation();
const result = await rpc.demo.echo.mutate({ message: "hi", tag: null });

// Subscriptions: useSubscription (React hook) and subscribe (imperative, returns abort fn)
rpc.demo.ticker.useSubscription({}, {
  onOpen: () => console.log("connected"),
  onEvent: (event) => console.log(event.seq, event.at.toString()),
  onError: (err) => console.error(err),
  onClose: () => console.log("closed"),
});
```

Non-2xx responses throw an `RpcError` carrying `code`, `message`, `status`, `requestId`, and optional `details`.

---

## Using the Python Client

If you configure `-Ajrpc.py.<surface>=<output-dir>`, `mvn compile` generates a self-contained Python package (`__init__.py`, `types.py`, `client.py`, `runtime.py`) using `msgspec` structs and synchronous `httpx2` calls.

### Install dependencies

```sh
pip install msgspec httpx2
```

### Call procedures

Set `JRPC_URL` (including the surface base path, e.g. `https://api.example.com/worker-rpc`) and `JRPC_TOKEN` in the environment, then use the cached `client()` helper:

```python
from myapp._rpc import client
from myapp._rpc.types import HelloInput

resp = client().demo.hello(HelloInput(name="worker"))
print(resp.greeting)
```

You can also instantiate `Client(Runtime(url, token))` directly if you prefer explicit configuration.

> **Note:** `@Subscription` procedures are not supported on surfaces that emit a Python client — adding one will fail compilation so you find out at build time.

---

{% include_relative spec.md %}

## License

Apache-2.0. See [`LICENSE`](https://github.com/pumpupai/jrpc/blob/main/LICENSE).
