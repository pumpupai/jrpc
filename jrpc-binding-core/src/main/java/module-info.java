@org.jspecify.annotations.NullMarked
module com.pumpup.jrpc.binding {
  requires com.pumpup.jrpc.api;

  requires static lombok;
  requires org.jspecify;

  exports com.pumpup.jrpc.binding;
}
