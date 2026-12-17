package com.pumpup.jrpc.codegen;

import java.util.ArrayDeque;

/// Greedy Wadler pretty-printer. Walks a `Doc` tree, deciding for each `Group` whether
/// it fits on the remaining width (flat) or must break.
///
/// "Greedy" means each `Group` is decided in isolation — we don't look ahead past the
/// group when deciding fit. This is faster and good enough for codegen output where
/// groups are small and self-contained. The optimal-but-slower variant would
/// backtrack, which is unnecessary here.
final class PrettyPrinter {
  private PrettyPrinter() {
  }

  /// Default line-width budget — matches the project's Java line length convention.
  static final int DEFAULT_WIDTH = 100;

  /// Convenience overload using the default width.
  static String render(Doc doc) {
    return render(doc, DEFAULT_WIDTH);
  }

  /// Render `doc` to a string with the given column width budget. Output is
  /// deterministic given `(doc, width)` — driving golden-file tests.
  static String render(Doc doc, int width) {
    var sb = new StringBuilder();
    var stack = new ArrayDeque<Cmd>();
    stack.push(new Cmd(0, Mode.BREAK, doc));
    int col = 0;
    // A line's indent is written with its first text, so a blank line carries no trailing spaces.
    int pendingIndent = 0;

    while (!stack.isEmpty()) {
      var c = stack.pop();
      col = switch (c.doc()) {
        case Doc.Nil _ -> col;

        // Literal text — append verbatim and advance the column counter.
        case Doc.Text(var s) -> {
          if (!s.isEmpty()) {
            sb.repeat(' ', pendingIndent);
            pendingIndent = 0;
          }
          sb.append(s);
          yield col + s.length();
        }

        // Soft line — flat-text when in FLAT mode, real newline + indent when broken.
        case Doc.Line(var flat) -> {
          if (c.mode() == Mode.FLAT) {
            sb.append(flat);
            yield col + flat.length();
          }
          sb.append('\n');
          pendingIndent = c.indent();
          yield c.indent();
        }

        // Hard line — always a real newline + indent regardless of mode.
        case Doc.HardLine _ -> {
          sb.append('\n');
          pendingIndent = c.indent();
          yield c.indent();
        }

        // Concatenation — push right then left so left is processed first.
        case Doc.Concat(var a, var b) -> {
          stack.push(new Cmd(c.indent(), c.mode(), b));
          stack.push(new Cmd(c.indent(), c.mode(), a));
          yield col;
        }

        // Nest — bump indent for everything inside.
        case Doc.Nest(var j, var inner) -> {
          stack.push(new Cmd(c.indent() + j, c.mode(), inner));
          yield col;
        }

        // Group — the choice point. Try flat; commit to flat if it fits, else break.
        case Doc.Group(var inner) -> {
          var mode = fits(inner, width - col) ? Mode.FLAT : Mode.BREAK;
          stack.push(new Cmd(c.indent(), mode, inner));
          yield col;
        }

        // IfBreak — pick the side matching the enclosing group's mode.
        case Doc.IfBreak(var broken, var flat) -> {
          stack.push(new Cmd(c.indent(), c.mode(), c.mode() == Mode.FLAT ? flat : broken));
          yield col;
        }
      };
    }

    return sb.toString();
  }

  /// True if the flat rendering of `d` fits in `remaining` columns. Walks `d`'s
  /// content treating soft `Line`s as their flat text and bailing on `HardLine`
  /// (which would force a break).
  private static boolean fits(Doc d, int remaining) {
    var work = new ArrayDeque<Doc>();
    work.push(d);
    while (remaining >= 0 && !work.isEmpty()) {
      remaining = switch (work.pop()) {
        case Doc.Nil _ -> remaining;
        case Doc.Text(var s) -> remaining - s.length();
        case Doc.Line(var flat) -> remaining - flat.length();

        // HardLine inside a flat candidate makes the whole group not fit — force break
        // by signalling overflow.
        case Doc.HardLine _ -> -1;

        case Doc.Concat(var a, var b) -> {
          work.push(b);
          work.push(a);
          yield remaining;
        }
        case Doc.Nest(_, var inner) -> {
          work.push(inner);
          yield remaining;
        }
        case Doc.Group(var inner) -> {
          work.push(inner);
          yield remaining;
        }
        // A flat candidate takes the flat side.
        case Doc.IfBreak(_, var flat) -> {
          work.push(flat);
          yield remaining;
        }
      };
    }
    return remaining >= 0;
  }

  /// One frame in the rendering work stack.
  private record Cmd(int indent, Mode mode, Doc doc) {
  }

  /// Whether the surrounding `Group` is being rendered flat or broken.
  private enum Mode {
    FLAT,
    BREAK
  }
}
