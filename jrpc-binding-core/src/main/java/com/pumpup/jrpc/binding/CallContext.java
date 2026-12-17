package com.pumpup.jrpc.binding;

import org.jspecify.annotations.Nullable;

import com.pumpup.jrpc.api.AuthContext;
import com.pumpup.jrpc.api.EventEmitter;
import com.pumpup.jrpc.api.SubscriptionContext;

/// All per-request, dispatcher-injected contexts bundled together. Lives as a
/// single arg on `ProcedureHandle.invoke` so adding a new injectable type later
/// (request id, metrics scope, etc.) is one record-component change rather than
/// a new positional parameter at every call site.
///
/// `subscription` and `emitter` are subscription-only — the dispatcher passes
/// `null` for both on Query/Mutation paths. A Q/M procedure that mistakenly
/// declares either parameter would receive null at runtime; that misuse is
/// far-fetched enough not to warrant a no-op singleton with throw semantics.
public record CallContext(
    AuthContext auth,
    @Nullable SubscriptionContext subscription,
    @Nullable EventEmitter<?> emitter) {
}
