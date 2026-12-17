@org.jspecify.annotations.NullMarked
module com.pumpup.jrpc.helidon {
  requires java.logging;

  requires com.pumpup.jrpc.api;
  requires com.pumpup.jrpc.binding;

  // Helidon — static so consumer brings them at runtime
  requires static io.helidon.json;
  requires static io.helidon.json.binding;
  requires static io.helidon.http;
  requires static io.helidon.webserver;
  requires static io.helidon.webserver.sse;
  requires static io.helidon.service.registry;
  requires static io.helidon.security;
  requires static io.helidon.security.jwt;
  requires static io.helidon.config;
  requires static io.helidon.builder.api;
  requires static io.helidon.config.metadata;

  requires static lombok;
  requires org.jspecify;
  requires static org.jetbrains.annotations;
  requires io.helidon.security.providers.common;

  exports com.pumpup.jrpc.helidon;
}
