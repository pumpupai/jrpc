package com.pumpup.jrpc.spring;

import org.springframework.web.servlet.function.ServerRequest;

import com.pumpup.jrpc.api.AuthContext;

/// Builds the per-request [AuthContext] the RPC dispatcher passes to procedure
/// methods. The jrpc-spring binding stays domain-agnostic — consumers register
/// a `@Component` implementation that reads claims from whatever auth provider
/// they use (typically via `SecurityContextHolder`, since Spring Security has
/// already populated it before this filter chain runs).
///
/// `req` is provided for parity with the helidon binding but most Spring impls
/// will ignore it and read `SecurityContextHolder` directly.
@FunctionalInterface
public interface AuthContextFactory {
  AuthContext from(ServerRequest req);
}
