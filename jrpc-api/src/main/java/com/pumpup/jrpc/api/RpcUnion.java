package com.pumpup.jrpc.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Marks a sealed interface as an RPC sum type: its permitted subclasses must all be plain
/// records, encoded over the wire as a discriminated union with a `type` field whose value is
/// the arm's simple class name. Spring-only; arms may not declare a `type` component or type
/// parameters, and must be referenced through this interface (not standalone).
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface RpcUnion {
}
