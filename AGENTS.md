# jrpc

tRPC-style RPC framework over plain HTTP/JSON. **Spec — modules, wire contract, type rule map, codegen config: `docs/spec.md`**. Authoring an endpoint and setting up the clients: `docs/index.md` (the Pages site).

Reactor modules: `jrpc-api` (annotations, exceptions, `RpcError`, `AuthContext`) · `jrpc-codegen` (APT processor + emitters + the hand-written `runtime.ts` / `runtime.py`) · `jrpc-binding-core` · `jrpc-spring` (**the main binding** — gotchas in `jrpc-spring/AGENTS.md`) · `jrpc-helidon`. **Strict no-cross-imports** between them.

`runtime.ts` and `runtime.py` are hand-written at `jrpc-codegen/src/main/resources/com/pumpup/jrpc/codegen/` and copied verbatim by APT into the consumer's output dirs on every compile.

## Commands

- `mise run install` — `mvn install -DskipTests`, puts every module in `~/.m2`
- `mise run test` — `mvn verify`
- Release: push a `v*` tag; `.github/workflows/release.yml` runs `mvn -Prelease deploy` to Maven Central. Check the release profile locally with `mvn -Prelease -Dgpg.skip verify`

## Gotchas

- **After editing `jrpc-codegen`**, run `mise run install` before building a consumer. The APT classpath resolves against `~/.m2`, not a reactor's `target/classes`, so the old processor jar stays in use — symptom: `Bad service configuration file, or exception thrown while constructing Processor object`
- **After editing `runtime.ts` / `runtime.py`** (codegen *resources*): `mise run install`, then a full rebuild of the consumer. APT doesn't re-fire on a resource-only change, so an incremental build leaves the copied runtime stale
- **The codegen output dir isn't tracked by `javac`'s incremental build** — run a full `mvn compile` of the consumer after annotation changes, never just an IDE recompile, or `types.ts`/`client.ts` go stale
- **`runtime.ts` MUST guard `JSON.parse(msg.data)` with `if (!msg.data) return`** — `@microsoft/fetch-event-source` dispatches `onMessage` on the blank-line terminator after a `:keep-alive` comment with empty `data` (violating the EventSource spec). Without the guard, mid-stream keep-alives surface as `Unexpected end of JSON input`
- **Subscription error windows**: parse/invoke errors can still return an `RpcError` envelope; once the response is committed, a mid-stream error can only be logged. The dispatcher enforces this split
- React 19 strict-mode dev double-mounts components, so the server sees two connect/disconnect cycles per `useSubscription` mount. Acceptable noise
- **Release javadoc runs with `doclint` `all,-reference`** — Helidon's generated `__ServiceDescriptor` sources link a constructor javadoc can't resolve

Framework limits knowingly left as they are: `KNOWN-ISSUES.md`.

### Helidon binding only

`jrpc-helidon` is maintained but not the main binding — these apply only when working inside that module:

- DTOs must be in an `opens` package — Helidon JSON Binding is reflection-based — and annotated `@Json.Entity`. `@Json.Ignore` on records hits a known Helidon bug (#11578), so keep them plain records
- SSE events must set `mediaType(MediaTypes.APPLICATION_JSON)` on `SseEvent.builder()`, else Helidon can't find a media writer and `sink.emit` throws `UnsupportedTypeException`. `SseBridge` handles this
- SSE comment-only emits (`SseEvent.builder().comment(x).build()`) corrupt the next event: `data` defaults to the non-null `NO_DATA` sentinel, Helidon 4.4.1's `DataWriterSseSink.emit` guards on `data != null`, enters the data branch, throws while serialising the sentinel, and leaves a half-written `data:` in the buffer. Keep-alive emits are disabled in `SseEventEmitter` until upstream is fixed; revisit before shipping behind a proxy with an idle timeout. Inspect the wire with `curl -sN … | hexdump -C` — Chrome DevTools hides SSE comments
- A Helidon consumer must depend on `helidon-webserver-sse` and `requires io.helidon.webserver.sse`; `jrpc-helidon` declares them `provided`/`requires static`, so a missing dep is a runtime `NoClassDefFoundError: io/helidon/webserver/sse/SseSink`

## Java style

Java 25 (`maven.compiler.release` in the parent pom), no preview features. 2-space indent, 120 cols. `///` markdown javadoc, 1–2 lines. Sealed interfaces of records for sum types, exhaustive `switch` at the use site. Internal module deps use `${project.version}`.
