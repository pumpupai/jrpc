package com.pumpup.jrpc.binding;

import com.pumpup.jrpc.api.RpcError;
import com.pumpup.jrpc.api.RpcException;

/// Maps a thrown exception to an `RpcError` envelope + HTTP status. Sealed-switch
/// over `RpcException` for known cases; anything else becomes `500 INTERNAL` with a fixed message.
/// Framework-agnostic — each binding wraps this and writes the result to its native
/// response type.
public final class RpcExceptionStatusMapper {
  private RpcExceptionStatusMapper() {
  }

  public record StatusAndError(int httpStatus, RpcError error) {
  }

  public static StatusAndError mapAndStatus(Throwable t, String requestId) {
    return switch (t) {
      case RpcException rpc ->
        new StatusAndError(rpc.getHttpStatus(),
            new RpcError(rpc.getCode(), rpc.getMessage(), requestId, rpc.getDetails()));
      // never echo the exception message: it can carry internals; requestId ties it to the server log
      default -> new StatusAndError(500, new RpcError("INTERNAL", "Internal error", requestId, null));
    };
  }
}
