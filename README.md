# jrpc

[![Maven Central](https://img.shields.io/maven-central/v/com.pumpup/jrpc-api)](https://central.sonatype.com/artifact/com.pumpup/jrpc-api)
[![Java 25+](https://img.shields.io/badge/Java-25%2B-blue)](https://openjdk.org/)
[![License](https://img.shields.io/badge/License-Apache--2.0-green)](LICENSE)

**End-to-end typesafe RPC for modern Java backends.**

Write plain Java methods using records and sealed interfaces. Run `mvn compile`. Get a fully typed TypeScript client (with TanStack Query hooks) and Python client — no OpenAPI specs, no Swagger annotations, and no manual DTO sync.

Inspired by [tRPC](https://trpc.io/) and [Vaadin Hilla](https://vaadin.com/hilla), and battle-tested in production at [Pump Up](https://pumpup.com) for over a year.

**[Read the Documentation](https://pumpupai.github.io/jrpc/)** &bull; **[Reference & Wire Spec](docs/spec.md)**

---

## Why jrpc?

If you love modern Java on the backend and TypeScript + React on the frontend, keeping the boundary between them in sync is usually miserable. OpenAPI generators choke on sealed interfaces and sum types, Jackson annotations clutter your domain records, and every date field turns back into a raw string on the client.

jrpc takes the tRPC approach to Java:

- **Your Java code is the single source of truth.** Endpoints are plain Java methods taking and returning Java `record`s. An annotation processor emits your client code every time you compile.
- **First-class modern Java.** Records, enums, `Optional`/`@Nullable`, and sealed interfaces as discriminated unions (`@RpcUnion`) all translate cleanly into idiomatic TypeScript and Python.
- **Automatic `Temporal` dates.** Java `Instant`, `LocalDate`, `LocalTime`, `Duration`, and friends are automatically hydrated into real `Temporal` objects on the TypeScript client — not stringly-typed timestamps.
- **TanStack Query out of the box.** Every `@Query`, `@Mutation`, and `@Subscription` gets React hooks (`useQuery`, `useMutation`, `useSubscription`), cache invalidation helpers, and imperative escape hatches.
- **Plain HTTP/JSON on the wire.** Queries are `GET`s, mutations are `POST`s, and subscriptions are Server-Sent Events (SSE). Every request is easy to inspect in Chrome DevTools or call with `curl`.
- **Multi-client surfaces.** Serve a React web app and a Python worker from the same Java backend without leaking types between them.

---

## A quick taste

### 1. Write an endpoint in Java

```java
@Service
@RpcEndpoint(prefix = "todos", surface = "web")
public class TodoEndpoint implements RpcBean {
  public record ListInput(boolean includeDone) {}
  public record Todo(String id, String title, Instant createdAt, boolean done) {}
  public record ListOutput(List<Todo> items) {}

  public record CreateInput(String title) {}
  public record WatchInput() {}

  @RpcUnion
  public sealed interface TodoEvent permits Created, Completed {}
  public record Created(Todo todo) implements TodoEvent {}
  public record Completed(String id) implements TodoEvent {}

  @Query
  public ListOutput list(ListInput in, AuthContext auth) {
    // ...
  }

  @Mutation
  public Todo create(CreateInput in, AuthContext auth) {
    // ...
  }

  @Subscription
  public void watch(WatchInput in, AuthContext auth, EventEmitter<TodoEvent> emit)
      throws InterruptedException {
    // Runs on a virtual thread — blocking calls are fine
    emit.send(new Created(todo));
  }
}
```

### 2. Call it from TypeScript / React

Run `mvn compile`, and jrpc generates a typed client with autocomplete for every endpoint, input, output, and discriminated union:

```tsx
import { rpc } from "./rpc/generated/client";

function TodoList() {
  // Full TanStack Query hook — `data.items[0].createdAt` is a real Temporal.Instant
  const { data, isLoading } = rpc.todos.list.useQuery({ includeDone: false });

  const createTodo = rpc.todos.create.useMutation({
    onSuccess: () => rpc.todos.list.invalidate(),
  });

  // Live SSE updates with narrowed discriminated unions
  rpc.todos.watch.useSubscription({}, {
    onEvent: (event) => {
      if (event.type === "Created") {
        console.log("New todo:", event.todo.title);
      }
    },
  });

  // ...
}
```

---

## Features

- **Three procedure kinds:** `@Query`, `@Mutation`, and `@Subscription` (SSE with automatic reconnect and `Last-Event-ID` resume)
- **Rich type mapping:** records, enums, `@RpcUnion` sealed interfaces, `List`/`Set`/`Map`, `Optional`/`@Nullable`, `java.time.*` (`Temporal` in TS, `datetime` in Python), `UUID`, `byte[]`, and MongoDB `ObjectId` / `Document`
- **TypeScript client:** TanStack Query v5 hooks, imperative methods, automatic `Temporal` hydration, branded `ObjectId`, and typed `RpcError` handling
- **Python client:** synchronous `httpx2` + `msgspec` structs with tagged unions and keyword-safe field names
- **Server bindings:** Spring MVC (`jrpc-spring`, with Spring Boot auto-configuration) and Helidon SE (`jrpc-helidon`)
- **Clean error handling:** sealed `RpcException` hierarchy with automatic HTTP status mapping and a pluggable `RpcExceptionTranslator`

## Requirements

- **Backend:** Java 25+
- **TypeScript client:** TypeScript 6.0+, React 18+, TanStack Query 5
- **Python client:** Python 3.12+

## How it fits together

```mermaid
flowchart LR
  spring[jrpc-spring] --> api[jrpc-api]
  helidon[jrpc-helidon] --> api
  codegen[jrpc-codegen] --> api
  codegen -. generates .-> ts[TypeScript client]
  codegen -. generates .-> py[Python client]
```

---

## Getting Started

Head over to the **[documentation](https://pumpupai.github.io/jrpc/)** for Maven coordinates, Spring Boot setup, TypeScript & Python client configuration, and the full type and wire-protocol reference.

---

## Building from Source

If you want to contribute or build jrpc locally, install Java 25 and Maven 3.9.14+ (or let [mise](https://mise.jdx.dev) install everything from `mise.toml`):

```sh
mise run install   # mvn install -DskipTests
mise run test      # mvn verify
mise run lint      # run linters and format checks
mise run fmt       # auto-format code
```

## License

Apache-2.0. See [`LICENSE`](LICENSE).
