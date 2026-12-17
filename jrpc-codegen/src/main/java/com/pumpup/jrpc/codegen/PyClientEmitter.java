package com.pumpup.jrpc.codegen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

import static com.pumpup.jrpc.codegen.Doc.*;
import static com.pumpup.jrpc.codegen.PyTypeEmitter.INDENT;

/// Emits `client.py`: one class per prefix whose methods call the runtime, and a `Client` that
/// holds one of each. Names are the Java ones (`client.todoList.patch(…)`); output is sorted.
final class PyClientEmitter {
  private PyClientEmitter() {
  }

  /// Render the full `client.py` source.
  static String emit(List<ProcedureMetadata> procedures) {
    var byPrefix = new LinkedHashMap<String, List<ProcedureMetadata>>();
    procedures.stream()
        .sorted(Comparator.comparing(ProcedureMetadata::prefix).thenComparing(ProcedureMetadata::methodName))
        .forEach(p -> byPrefix.computeIfAbsent(p.prefix(), _ -> new ArrayList<>()).add(p));

    var classes = new ArrayList<Doc>();
    byPrefix.forEach((prefix, procs) -> classes.add(prefixClass(prefix, procs)));
    classes.add(clientClass(List.copyOf(byPrefix.keySet())));

    var doc = concat(
        PyTypeEmitter.HEADER,
        hardline(),
        lines("from . import types", "from .runtime import Runtime"),
        hardline(),
        hardline(),
        PyTypeEmitter.topLevel(classes));
    return PrettyPrinter.render(doc, PyTypeEmitter.WIDTH);
  }

  /// Render the package's `__init__.py`: `client()`, the one client of this process, made on first use.
  static String emitInit() {
    var body = concat(
        text("\"\"\"The client for `JRPC_URL` and `JRPC_TOKEN`.\"\"\""),
        hardline(),
        text("return Client(Runtime.from_env())"));
    var client = block(text("def client() -> Client:"), body);
    var doc = concat(
        PyTypeEmitter.HEADER,
        hardline(),
        lines("import functools", "", "from .client import Client", "from .runtime import Runtime"),
        hardline(),
        hardline(),
        text("@functools.cache"),
        hardline(),
        client,
        hardline());
    return PrettyPrinter.render(doc, PyTypeEmitter.WIDTH);
  }

  /// `class TodoList:` holding the runtime, with one method per procedure.
  private static Doc prefixClass(String prefix, List<ProcedureMetadata> procs) {
    var members = new ArrayList<Doc>();
    members.add(block(text("def __init__(self, runtime: Runtime) -> None:"), text("self._runtime = runtime")));
    procs.forEach(p -> members.add(procedureMethod(p)));
    return block(
        text("class %s:".formatted(PyTypeMapper.toPascalCase(prefix))),
        join(concat(hardline(), hardline()), members));
  }

  /// `def create(self, req: types.In) -> types.Out:` returning the decoded response.
  private static Doc procedureMethod(ProcedureMetadata p) {
    var params = List.of(text("self"), text("req: types.%s".formatted(p.inputType())));
    var signature = concat(
        text("def %s".formatted(PyTypeMapper.toPyName(p.methodName()))),
        PyTypeEmitter.args("(", ") -> types.%s:".formatted(p.outputType()), params));
    var call = text("return self._runtime.call(\"%s\", req, types.%s)".formatted(p.fullName(), p.outputType()));
    return block(signature, call);
  }

  /// `class Client:` with one attribute per prefix.
  private static Doc clientClass(List<String> prefixes) {
    var attrs = prefixes.stream()
        .map(p -> text("self.%s = %s(runtime)".formatted(PyTypeMapper.toPyName(p), PyTypeMapper.toPascalCase(p))))
        .toList();
    var init = block(text("def __init__(self, runtime: Runtime) -> None:"), join(hardline(), attrs));
    return block(text("class Client:"), init);
  }

  /// `header` followed by `body` indented on the next line.
  private static Doc block(Doc header, Doc body) {
    return concat(header, nest(INDENT, concat(hardline(), body)));
  }
}
