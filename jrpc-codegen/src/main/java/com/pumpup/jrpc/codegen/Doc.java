package com.pumpup.jrpc.codegen;

import java.util.List;

/// Wadler-style pretty-printer document. A `Doc` is a layout-agnostic description of
/// some output; the actual line-breaking and indentation are decided by `PrettyPrinter`
/// based on a width budget.
///
/// The core combinators:
/// - `nil()` — empty
/// - `text(s)` — literal
/// - `line()` — soft line (flattens to a space)
/// - `softline()` — soft line (flattens to empty)
/// - `hardline()` — never flattens; always a real newline
/// - `concat(...)` — sequential composition
/// - `nest(n, d)` — add `n` spaces to indent on every line break under `d`
/// - `group(d)` — try `d` flat (lines→flat-text) if it fits in remaining width, else
///   render it as-is. The "fits on one line vs breaks" decision is made here.
/// - `ifBreak(broken, flat)` — `broken` when the enclosing group breaks, else `flat`
///   (Leijen's `flatAlt`), e.g. a trailing comma only on a broken list.
///
/// All output bookkeeping (commas, indent, newlines) is the printer's job. Builders
/// just compose `Doc`s.
sealed interface Doc {

  /// Empty document — produces no output.
  record Nil() implements Doc {
  }

  /// Literal text — emitted verbatim. Must NOT contain newlines (use `hardline()`
  /// instead so indent is tracked correctly).
  record Text(String s) implements Doc {
  }

  /// Soft line — when the enclosing `Group` is rendered flat, this becomes
  /// `flatText` (typically `" "` or `""`). Otherwise becomes a real newline +
  /// current indent.
  record Line(String flatText) implements Doc {
  }

  /// Hard line — always a real newline. A `Group` containing a `HardLine` cannot
  /// flatten and is forced to break.
  record HardLine() implements Doc {
  }

  /// Sequential composition — `left` then `right`.
  record Concat(Doc left, Doc right) implements Doc {
  }

  /// Add `indent` spaces to the running indent for every line break inside `inner`.
  record Nest(int indent, Doc inner) implements Doc {
  }

  /// The choice point — printer tries flat form first; if it doesn't fit in remaining
  /// width, falls back to broken form.
  record Group(Doc inner) implements Doc {
  }

  /// `broken` when the enclosing `Group` breaks, `flat` when it renders flat.
  record IfBreak(Doc broken, Doc flat) implements Doc {
  }

  // -- Construction helpers --

  /// Empty doc — useful as a starting accumulator for folds.
  static Doc nil() {
    return new Nil();
  }

  /// Literal text. Must not contain newlines (split into `text() + hardline()` instead).
  static Doc text(String s) {
    return new Text(s);
  }

  /// Soft line that flattens to a space — typical between items in a comma-separated list.
  static Doc line() {
    return new Line(" ");
  }

  /// Soft line that flattens to empty — typical immediately after `(` or before `)`.
  static Doc softline() {
    return new Line("");
  }

  /// Always a real newline; forces enclosing `Group` to break.
  static Doc hardline() {
    return new HardLine();
  }

  /// Concatenate any number of docs left-to-right.
  static Doc concat(Doc... docs) {
    Doc acc = nil();
    for (var d : docs)
      acc = new Concat(acc, d);
    return acc;
  }

  /// Increase indent by `n` for line breaks under `inner`.
  static Doc nest(int n, Doc inner) {
    return new Nest(n, inner);
  }

  /// Try `inner` flat; fall back to broken if it doesn't fit.
  static Doc group(Doc inner) {
    return new Group(inner);
  }

  /// `broken` in a broken group, `flat` in a flat one.
  static Doc ifBreak(Doc broken, Doc flat) {
    return new IfBreak(broken, flat);
  }

  /// Intersperse `sep` between items — `[a, b, c]` becomes `a sep b sep c`.
  static Doc join(Doc sep, List<Doc> items) {
    if (items.isEmpty())
      return nil();
    Doc acc = items.getFirst();
    for (int i = 1; i < items.size(); i++) {
      acc = concat(acc, sep, items.get(i));
    }
    return acc;
  }

  /// Multi-line literal helper — each string becomes a line, terminated with hardline.
  /// Pass `""` for a blank line.
  static Doc lines(String... ls) {
    Doc acc = nil();
    for (var l : ls)
      acc = concat(acc, text(l), hardline());
    return acc;
  }

  /// "Open / indented body / close" — wraps a single Doc `body` between `open` and
  /// `close` brackets. Soft lines on either side of body flatten to spaces, so the
  /// flat form is `open body close` and the broken form indents body by `indent` underneath.
  /// Grouped so the printer decides flat-vs-break automatically.
  static Doc enclose(int indent, String open, String close, Doc body) {
    return group(concat(
        text(open),
        nest(indent, concat(line(), body)),
        line(),
        text(close)));
  }

  /// Comma-separated `items` inside `open`/`close` brackets — `{ a, b, c }` when flat,
  /// one item per line when broken. Empty `items` collapses to `openclose`
  /// (e.g. `{}`).
  static Doc bracketed(int indent, String open, String close, List<Doc> items) {
    if (items.isEmpty())
      return concat(text(open), text(close));
    var body = join(concat(text(","), line()), items);
    return enclose(indent, open, close, body);
  }

  /// Like `bracketed`, but always breaks (uses `hardline()`) — every item gets its
  /// own line. Use for top-level declarations where stable diffs matter more than
  /// compactness. Items inside may still flatten/break independently.
  static Doc bracketedMultiline(int indent, String open, String close, List<Doc> items) {
    if (items.isEmpty())
      return concat(text(open), text(close));
    var sep = concat(text(","), hardline());
    return concat(
        text(open),
        nest(indent, concat(hardline(), join(sep, items))),
        hardline(),
        text(close));
  }
}
