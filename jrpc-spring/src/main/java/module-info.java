/// Open: Spring scans, injects and binds config into these classes by reflection.
@org.jspecify.annotations.NullMarked
open module com.pumpup.jrpc.spring {
  requires java.logging;
  requires org.slf4j;

  requires com.pumpup.jrpc.api;
  requires com.pumpup.jrpc.binding;

  requires spring.beans;
  requires spring.boot;
  requires spring.boot.autoconfigure;
  requires spring.context;
  requires spring.core;
  requires spring.web;
  requires spring.webmvc;
  requires tools.jackson.core;
  requires tools.jackson.databind;
  requires com.fasterxml.jackson.annotation;
  requires jakarta.validation;

  requires static lombok;
  requires org.jspecify;

  exports com.pumpup.jrpc.spring;
}
