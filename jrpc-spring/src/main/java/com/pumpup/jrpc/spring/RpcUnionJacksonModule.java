package com.pumpup.jrpc.spring;

import java.util.Arrays;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.Version;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.Annotated;
import tools.jackson.databind.introspect.NopAnnotationIntrospector;
import tools.jackson.databind.jsontype.NamedType;
import tools.jackson.databind.module.SimpleModule;
import org.springframework.stereotype.Component;

import com.pumpup.jrpc.api.RpcUnion;

/// Makes `@RpcUnion` sealed interfaces polymorphic on the wire: a `type` discriminator
/// (`Id.NAME` / `As.PROPERTY`) whose value is each record arm's simple class name. No per-arm
/// annotations — the permitted subclasses are read from the sealed `permits` clause.
@Component
public class RpcUnionJacksonModule extends SimpleModule {

  public RpcUnionJacksonModule() {
    super("RpcUnionJacksonModule", Version.unknownVersion());
  }

  /// Append (not insert) the introspector so it only contributes for `@RpcUnion` types and
  /// otherwise defers to Jackson's primary introspector.
  @Override
  public void setupModule(SetupContext context) {
    super.setupModule(context);
    context.appendAnnotationIntrospector(new RpcUnionIntrospector());
  }

  /// No-opinion (`null`) for everything except an `@RpcUnion` sealed interface or one of its arm
  /// records, for which it synthesizes the `@JsonTypeInfo` shape and enumerates the arms as
  /// subtypes. Answering for the arms too means a union value serialized at the root (by its
  /// runtime type) still carries the `type` discriminator — not just when nested in a field.
  private static final class RpcUnionIntrospector extends NopAnnotationIntrospector {

    @Override
    public JsonTypeInfo.@Nullable Value findPolymorphicTypeInfo(MapperConfig<?> config, Annotated ann) {
      if (unionFor(ann.getRawType()) == null) {
        return null;
      }
      return JsonTypeInfo.Value.construct(
          JsonTypeInfo.Id.NAME, JsonTypeInfo.As.PROPERTY, "type", null, false, null);
    }

    @Override
    public @Nullable List<NamedType> findSubtypes(MapperConfig<?> config, Annotated a) {
      var union = unionFor(a.getRawType());
      if (union == null) {
        return null;
      }
      return Arrays.stream(union.getPermittedSubclasses())
          .map(c -> new NamedType(c, c.getSimpleName()))
          .toList();
    }

    /// The `@RpcUnion` interface for `c` — `c` itself if it is one, else the `@RpcUnion` sealed
    /// interface it directly implements (an arm), else `null`.
    private static @Nullable Class<?> unionFor(Class<?> c) {
      if (isRpcUnion(c)) {
        return c;
      }
      for (var i : c.getInterfaces()) {
        if (isRpcUnion(i)) {
          return i;
        }
      }
      return null;
    }

    private static boolean isRpcUnion(Class<?> c) {
      return c.isInterface() && c.isSealed() && c.isAnnotationPresent(RpcUnion.class);
    }
  }
}
