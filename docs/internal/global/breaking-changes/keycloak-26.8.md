# Keycloak 26.8: SCIM identity provider linking

[Back: Breaking changes](README.md)

## Scope

Upgrade configuration and compatibility notes, updated 2026-12-08.

Baseline: Keycloak 26.7.5. Target: Keycloak 26.8.2.

We support multiple identity providers (IDPs) per organization, but only one
organization per IDP. Sharing an IDP between organizations is unsupported in our design.

## Upstream changes and current impact

Keycloak 26.8 introduces many-to-many organization–IDP associations. Domain routing
moves onto organization domains. During database migration, legacy IDP settings
including `kc.org.domain` are migrated and removed. Existing associations retain
managed membership. New associations default to unmanaged membership.

See the [Keycloak 26.8 migration guide](https://www.keycloak.org/docs/26.8.2/upgrading/#migrating-to-26-8-0).

The previous SCIM implementation read `kc.org.domain`. Removing that setting
produce no desired links and cause existing federated links to be removed during
provisioning. The updated implementation reads native organization domain mappings
and `SCIM_LINK_IDP_ANY`, and limits unlinking to IDPs linked to the current organization.
The method runs during POST, PUT, and PATCH provisioning.

`SCIM_LINK_IDP` is now honored: absent or false skips reconciliation and preserves
existing links. Previously, the setting was parsed but not checked by this method.

## Configuration

Continue using native Keycloak organization domain → IDP mappings. Use an
organization attribute for IDPs that should match any valid UPN domain:

| Attribute           | Value                       | Behavior                                                          |
| ------------------- | --------------------------- | ----------------------------------------------------------------- |
| `SCIM_LINK_IDP`     | `true` / `false`            | Enables reconciliation. Absent or false preserves existing links. |
| `SCIM_LINK_IDP_ANY` | Comma-separated IDP aliases | Listed IDPs qualify regardless of the user's valid UPN domain.    |

Example organization attributes:

```json
{
  "SCIM_LINK_IDP": ["true"],
  "SCIM_LINK_IDP_ANY": ["entra-common,another-idp"]
}
```

Store `SCIM_LINK_IDP_ANY` as one comma-separated string.
Each alias must exist and be linked to the provisioning
organization. Our supported design requires one organization per IDP. The new
Keycloak many-to-many capability is not used. Missing or empty `SCIM_LINK_IDP_ANY`
means no ANY override. The reason for requiring ANY logic, is the amount of domains that come in on users, are unpredicable and change with time.

The desired IDPs are the union of:

- IDPs mapped to organization domains matching the user's UPN domain.
- IDPs listed in this organization's `SCIM_LINK_IDP_ANY` attribute.

Preserve exact and wildcard domain matching. ANY applies even to valid UPN domains
not registered on the organization. It does not grant membership or client access.
The native domain mappings continue to apply when ANY is configured.

Keycloak continues handling normal browser routing. Its domain `autoRedirect`
setting does not enable or disable SCIM linking.

If there are no ANY aliases and no domains mapped to IDPs, skip reconciliation and
preserve existing links. Empty configuration is allowed. A missing or malformed
UPN, or a missing external ID, also skips reconciliation. Otherwise, aliases that
are not linked to the organization are configuration errors, and a valid policy
with no matching domain can remove nonmatching links within the organization.

See [organization configuration](../../realms/fint/config/keycloak/organizations.md#identity-providers)
for setup examples and [user provisioning](../../realms/fint/processes/provisioning.md)
for request behavior.

## Browser login compatibility

`OrgCookieAuthenticator` follows the upstream 26.8.2 cookie behavior while keeping
the custom organization access checks.

For native ID-Porten onboarding without email, leave the dedicated organization
domain list empty. An organization with domains uses email-domain matching for
automatic membership. A user without email cannot satisfy that gate.

## Migration procedure

Before upgrading a populated environment:

1. Back up the database and export the relevant configuration.
2. Check organization–IDP associations and domains.
3. Collect each organization legacy `ANY` IDPs into one comma-separated
   `SCIM_LINK_IDP_ANY` value before Keycloak removes the legacy setting.
4. Deploy the compatible provider code together with the Keycloak upgrade.
5. New links default to unmanaged membership. Change ID-porten to managed.
6. Verify migrated domain mappings, routing exclusions, and organization–IDP links.
7. Compare federated links before and after provisioning representative users,
   including outside-domain users covered by ANY and users matched by native domains.
