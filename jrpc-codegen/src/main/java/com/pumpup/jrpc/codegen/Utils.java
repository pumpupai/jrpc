package com.pumpup.jrpc.codegen;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.tools.Diagnostic;

/// Shared helpers for the codegen processor.
final class Utils {
  private Utils() {
  }

  /// Emit a compile-time error attributed to the offending source element.
  static void error(ProcessingEnvironment env, Element source, String msg) {
    env.getMessager().printMessage(Diagnostic.Kind.ERROR, "[jrpc-codegen] %s".formatted(msg), source);
  }
}
