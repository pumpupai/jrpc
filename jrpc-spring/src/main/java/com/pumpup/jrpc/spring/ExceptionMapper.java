package com.pumpup.jrpc.spring;

import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.ServerResponse;

import com.pumpup.jrpc.binding.RpcExceptionStatusMapper;

/// Spring-binding wrapper around `RpcExceptionStatusMapper` — turns a thrown
/// exception into a `ServerResponse` with the right status and JSON body.
final class ExceptionMapper {
  private ExceptionMapper() {
  }

  static ServerResponse toResponse(Throwable t, String requestId) {
    var mapped = RpcExceptionStatusMapper.mapAndStatus(t, requestId);
    return ServerResponse.status(mapped.httpStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(mapped.error());
  }
}
