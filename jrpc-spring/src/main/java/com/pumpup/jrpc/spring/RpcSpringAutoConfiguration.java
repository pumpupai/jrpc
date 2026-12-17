package com.pumpup.jrpc.spring;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

import com.pumpup.jrpc.api.RpcExceptionTranslator;

/// Spring Boot auto-configuration entry for `jrpc-spring`. Consumers don't need to
/// `@Import` or extend `@ComponentScan` — registering this class via
/// `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
/// pulls in `RpcDispatcher`, `RpcRoutingConfig`, and `RpcConfigProperties` automatically.
@AutoConfiguration
@ComponentScan(basePackageClasses = RpcSpringAutoConfiguration.class)
public class RpcSpringAutoConfiguration {

  /// No-op default — consumers override with a bean mapping their app exceptions to [RpcException]s.
  @Bean
  @ConditionalOnMissingBean
  RpcExceptionTranslator rpcExceptionTranslator() {
    return t -> null;
  }
}
