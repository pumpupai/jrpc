package com.pumpup.jrpc.api;

import java.util.Set;

/// Per-request auth context, injected as an unannotated method parameter on procedure methods.
/// All fields are populated — the dispatcher only constructs one for authenticated requests.
public interface AuthContext {
  /// The consumer's own stable user id, distinct from the IdP subject ([#extUserId()]).
  String userId();

  /// JWT `sub` claim — the IdP's stable opaque user id, not human-readable.
  String extUserId();

  /// JWT `email` claim — UI display + audit fields.
  String email();

  /// JWT `name` claim — full display name.
  String name();

  /// JWT `org_id` claim — the IdP's organisation id; surfaced for app-level audit logging.
  String extOrgId();

  /// The consumer's own stable org id, distinct from the IdP org id ([#extOrgId()]).
  String orgId();

  /// JWT `org_name` claim — display name for the org.
  String orgName();

  Set<String> roles();

  default boolean hasRole(String role) {
    return roles().contains(role);
  }
}
