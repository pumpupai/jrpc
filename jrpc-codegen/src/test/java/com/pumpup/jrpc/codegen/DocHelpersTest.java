package com.pumpup.jrpc.codegen;

import java.util.List;

import org.junit.jupiter.api.Test;

import static com.pumpup.jrpc.codegen.Doc.*;
import static org.assertj.core.api.Assertions.*;

/// Sanity tests for the `enclose` and `bracketed` helpers — the two patterns the
/// emitters lean on most.
class DocHelpersTest {

  /// Single-body `enclose` flattens with a space on each side when it fits.
  @Test
  void encloseFlattensWhenFitting() {
    assertThat(PrettyPrinter.render(enclose(2, "{", "}", text("body")), 100))
        .isEqualTo("{ body }");
  }

  /// Single-body `enclose` indents the body when it doesn't fit.
  @Test
  void encloseBreaksWhenTooWide() {
    assertThat(PrettyPrinter.render(enclose(2, "{", "}", text("body")), 5))
        .isEqualTo("""
            {
              body
            }""".stripTrailing());
  }

  /// `bracketed` empty list collapses to `{}` with no whitespace.
  @Test
  void bracketedEmptyCollapses() {
    assertThat(PrettyPrinter.render(bracketed(2, "{", "}", List.of()), 100))
        .isEqualTo("{}");
  }

  /// `bracketed` flat — items comma+space separated.
  @Test
  void bracketedFlat() {
    var doc = bracketed(2, "{", "}", List.of(text("a: 1"), text("b: 2"), text("c: 3")));
    assertThat(PrettyPrinter.render(doc, 100)).isEqualTo("{ a: 1, b: 2, c: 3 }");
  }

  /// `bracketed` broken — one item per indented line, comma separating.
  @Test
  void bracketedBroken() {
    var doc = bracketed(2, "{", "}", List.of(text("a: 1"), text("b: 2"), text("c: 3")));
    assertThat(PrettyPrinter.render(doc, 5))
        .isEqualTo("""
            {
              a: 1,
              b: 2,
              c: 3
            }""".stripTrailing());
  }
}
