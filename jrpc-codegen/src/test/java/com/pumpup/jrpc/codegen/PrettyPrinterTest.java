package com.pumpup.jrpc.codegen;

import org.junit.jupiter.api.Test;

import static com.pumpup.jrpc.codegen.Doc.*;
import static org.assertj.core.api.Assertions.*;

/// Sanity checks for the Wadler pretty-printer — the primitive behaviours and the
/// flat-vs-break decision under various width budgets.
class PrettyPrinterTest {

  /// Plain text passes through unchanged.
  @Test
  void rendersText() {
    assertThat(PrettyPrinter.render(text("hello"), 100)).isEqualTo("hello");
  }

  /// A `group` with a soft `line()` flattens to a space when it fits.
  @Test
  void flattensSmallGroup() {
    var doc = group(concat(text("{"), line(), text("kind: scalar"), line(), text("}")));
    assertThat(PrettyPrinter.render(doc, 100)).isEqualTo("{ kind: scalar }");
  }

  /// The same group breaks into multi-line form when the width budget is too small.
  @Test
  void breaksWhenTooWide() {
    var doc = group(concat(
        text("{"),
        nest(2, concat(line(), text("loooooooooong"))),
        line(),
        text("}")));
    assertThat(PrettyPrinter.render(doc, 5))
        .isEqualTo("""
            {
              loooooooooong
            }""".stripTrailing());
  }

  /// `hardline()` always breaks regardless of the surrounding group's fit.
  @Test
  void hardlineForcesBreak() {
    var doc = group(concat(text("a"), hardline(), text("b")));
    assertThat(PrettyPrinter.render(doc, 1000)).isEqualTo("a\nb");
  }

  /// `nest(n, ...)` indents broken lines under it by `n` spaces.
  @Test
  void nestIndentsBrokenLines() {
    var doc = concat(
        text("outer"),
        nest(4, concat(hardline(), text("inner"))),
        hardline(),
        text("end"));
    assertThat(PrettyPrinter.render(doc, 100)).isEqualTo("outer\n    inner\nend");
  }

  /// A `group` whose flat form exceeds the width breaks; its inner soft lines
  /// become real newlines.
  @Test
  void groupBreakWithMultipleSoftLines() {
    var items = java.util.List.of(text("one"), text("two"), text("three"));
    var doc = group(concat(
        text("["),
        nest(2, concat(line(), Doc.join(concat(text(","), line()), items))),
        line(),
        text("]")));

    // Wide budget — flat.
    assertThat(PrettyPrinter.render(doc, 100)).isEqualTo("[ one, two, three ]");

    // Narrow budget — broken with each item on its own line.
    assertThat(PrettyPrinter.render(doc, 5))
        .isEqualTo("""
            [
              one,
              two,
              three
            ]""".stripTrailing());
  }

  /// `ifBreak` takes its flat side in a flat group and its broken side in a broken one.
  @Test
  void ifBreakFollowsTheGroup() {
    var doc = group(concat(text("("), nest(4, concat(softline(), text("a"), ifBreak(text(","), nil()))), softline(),
        text(")")));
    assertThat(PrettyPrinter.render(doc, 100)).isEqualTo("(a)");
    assertThat(PrettyPrinter.render(doc, 2)).isEqualTo("(\n    a,\n)");
  }

  /// A blank line inside a `nest` carries no indent: the indent is written with the next text.
  @Test
  void blankLineCarriesNoIndent() {
    var doc = nest(4, concat(text("a"), hardline(), hardline(), text("b")));
    assertThat(PrettyPrinter.render(doc, 100)).isEqualTo("a\n\n    b");
  }
}
