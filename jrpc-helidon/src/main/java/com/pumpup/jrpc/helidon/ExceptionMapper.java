package com.pumpup.jrpc.helidon;

import io.helidon.webserver.http.ServerResponse;

import com.pumpup.jrpc.api.RpcError;
import com.pumpup.jrpc.binding.RpcExceptionStatusMapper;

/// Helidon-binding wrapper around the framework-agnostic
/// `RpcExceptionStatusMapper` — sets the HTTP status on `res` and returns the
/// error envelope for the caller to serialise.
final class ExceptionMapper {
  private ExceptionMapper() {
  }

  static RpcError mapAndStatus(Throwable t, ServerResponse res, String requestId) {
    var mapped = RpcExceptionStatusMapper.mapAndStatus(t, requestId);
    res.status(mapped.httpStatus());
    return mapped.error();
  }
}
