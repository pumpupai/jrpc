package com.pumpup.jrpc.api;

import java.util.Objects;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

/// Sealed hierarchy of well-defined RPC exceptions. The dispatcher's `ExceptionMapper`
/// uses an exhaustive switch over these to decide HTTP status + error code. Any other
/// `Throwable` is mapped to 500 / `INTERNAL`.
@Getter
public sealed abstract class RpcException extends RuntimeException
    permits RpcException.ValidationException,
    RpcException.NotFoundException,
    RpcException.ForbiddenException,
    RpcException.PaymentRequiredException,
    RpcException.UnauthenticatedException,
    RpcException.ConflictException,
    RpcException.RateLimitedException,
    RpcException.PayloadTooLargeException,
    RpcException.InternalRpcException,
    RpcException.UnavailableException,
    RpcException.TimeoutException {

  private final String code;
  private final int httpStatus;
  private final @Nullable Object details;

  protected RpcException(String code, int httpStatus, String message, @Nullable Object details,
      @Nullable Throwable cause) {
    super(message, cause);
    this.code = code;
    this.httpStatus = httpStatus;
    this.details = details;
  }

  /// Never null: every constructor takes a message.
  @Override
  public String getMessage() {
    return Objects.requireNonNull(super.getMessage());
  }

  /// Input failed validation (malformed JSON, missing required fields, type errors).
  public static final class ValidationException extends RpcException {
    public ValidationException(String message) {
      this(message, null, null);
    }

    public ValidationException(String message, @Nullable Object details) {
      this(message, details, null);
    }

    public ValidationException(String message, @Nullable Object details, @Nullable Throwable cause) {
      super("BAD_REQUEST", 400, message, details, cause);
    }
  }

  public static final class UnauthenticatedException extends RpcException {
    public UnauthenticatedException(String message) {
      super("UNAUTHENTICATED", 401, message, null, null);
    }
  }

  public static final class ForbiddenException extends RpcException {
    public ForbiddenException(String message) {
      super("FORBIDDEN", 403, message, null, null);
    }
  }

  /// The caller's account state refuses the call (billing) — a 402 the client resolves out of band.
  public static final class PaymentRequiredException extends RpcException {
    public PaymentRequiredException(String message) {
      super("PAYMENT_REQUIRED", 402, message, null, null);
    }
  }

  public static final class NotFoundException extends RpcException {
    public NotFoundException(String message) {
      super("NOT_FOUND", 404, message, null, null);
    }
  }

  public static final class ConflictException extends RpcException {
    public ConflictException(String message) {
      super("CONFLICT", 409, message, null, null);
    }
  }

  public static final class PayloadTooLargeException extends RpcException {
    public PayloadTooLargeException(String message) {
      super("PAYLOAD_TOO_LARGE", 413, message, null, null);
    }
  }

  public static final class RateLimitedException extends RpcException {
    public RateLimitedException(String message) {
      super("RATE_LIMITED", 429, message, null, null);
    }
  }

  public static final class InternalRpcException extends RpcException {
    public InternalRpcException(String message, @Nullable Throwable cause) {
      super("INTERNAL", 500, message, null, cause);
    }
  }

  public static final class UnavailableException extends RpcException {
    public UnavailableException(String message) {
      super("UNAVAILABLE", 503, message, null, null);
    }
  }

  public static final class TimeoutException extends RpcException {
    public TimeoutException(String message) {
      super("TIMEOUT", 504, message, null, null);
    }
  }
}
