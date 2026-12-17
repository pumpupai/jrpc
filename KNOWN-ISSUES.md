# RPC known issues

Limits of the framework knowingly left as they are. One row each.

| Area | Issue | Trigger / impact | Fix when it bites | Since |
| --- | --- | --- | --- | --- |
| `@RpcUnion` | A sealed sub-interface inside a union is not supported | An `@RpcUnion` interface that permits another sealed interface (e.g. `Payload` → `Request` → records). `TsTypeMapper.unionMap` fails the build with "@RpcUnion arm must be a record"; `RpcUnionJacksonModule` would register the sub-interface as an arm and drop the `type` field from a record that implements only the sub-interface. | Flatten nested sealed interfaces to their records in both `TsTypeMapper.unionMap` and `RpcUnionJacksonModule` (`findSubtypes`, `unionFor`). The generated TypeScript stays a flat union. | 2026-10-01 |
