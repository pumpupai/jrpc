package com.pumpup.jrpc.codegen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/// Copies a hand-written runtime (`runtime.ts`, `runtime.py`) from this jar's resources into
/// an output dir alongside the generated types and client.
///
/// Eventually `runtime.ts` will become a published npm package; for V1 it ships from
/// the codegen jar so first-clone works without a separate publish step.
final class RuntimeCopier {
  private RuntimeCopier() {
  }

  private static final String RESOURCE_DIR = "/com/pumpup/jrpc/codegen/";

  /// Copy the resource `fileName` from this jar into `outDir`, overwriting any prior version.
  static void copy(Path outDir, String fileName) throws IOException {
    var resourcePath = "%s%s".formatted(RESOURCE_DIR, fileName);
    try (var stream = RuntimeCopier.class.getResourceAsStream(resourcePath)) {
      if (stream == null) {
        throw new IOException("%s resource not found at %s".formatted(fileName, resourcePath));
      }
      Files.copy(stream, outDir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
    }
  }
}
