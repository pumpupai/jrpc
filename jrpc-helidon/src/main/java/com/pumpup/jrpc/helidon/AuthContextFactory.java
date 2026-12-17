package com.pumpup.jrpc.helidon;

import io.helidon.webserver.http.ServerRequest;

import com.pumpup.jrpc.api.AuthContext;

/// Builds the per-request [AuthContext] the RPC dispatcher passes to procedure methods.
/// The rpc framework stays domain-agnostic — consumers register a `@Service.Singleton`
/// implementation that knows how to read claims from their auth provider.
@FunctionalInterface
public interface AuthContextFactory {
  AuthContext from(ServerRequest req);
}
