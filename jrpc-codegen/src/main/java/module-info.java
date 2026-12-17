@org.jspecify.annotations.NullMarked
module com.pumpup.jrpc.codegen {
  requires java.compiler;
  requires com.pumpup.jrpc.api;
  requires static lombok;
  requires org.jspecify;

  exports com.pumpup.jrpc.codegen;
}
