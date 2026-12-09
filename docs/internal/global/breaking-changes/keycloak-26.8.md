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

The previous SCIM implementation read `kc.org.domain`. Removing that setting could
produce no desired links and cause existing federated links to be removed during
provisioning. The updated implementation reads native organization domain mappings
and `SCIM_LINK_IDP_ANY`, and limits unlinking to IDPs linked to the current organization.
The method runs during POST, PUT, and PATCH provisioning.

`SCIM_LINK_IDP` is now honored: absent or false skips reconciliation and preserves
existing links. Previously, the setting was parsed but not checked by this method.

## Configuration

Continue using native Keycloak organization domain → IDP mappings. Use an
organization attribute for IDPs that should match any valid UPN domain:

| Attribute           | Value                   | Behavior                                                          |
| ------------------- | ----------------------- | ----------------------------------------------------------------- |
| `SCIM_LINK_IDP`     | `true` / `false`        | Enables reconciliation. Absent or false preserves existing links. |
| `SCIM_LINK_IDP_ANY` | Comma-separated IDP aliases | Listed IDPs qualify regardless of the user's valid UPN domain.    |

Example organization attributes:

```json
{
  "SCIM_LINK_IDP": ["true"],
  "SCIM_LINK_IDP_ANY": ["entra-common,another-idp"]
}
```

Store `SCIM_LINK_IDP_ANY` as one comma-separated string. Split on commas, trim
whitespace, ignore empty entries, and deduplicate without changing alias case.
Multiple attribute values are rejected; combine existing values into one string. Each alias must exist and be linked to the provisioning
organization. Our supported design requires one organization per IDP; the new
Keycloak many-to-many capability is not used. Missing or empty `SCIM_LINK_IDP_ANY`
means no ANY override.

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
the custom organization access checks. `SSO_AUTH` stores the authenticated user ID.
If cookie validation deletes the current authentication-session root, the flow
restarts in a fresh root and redirects instead of rendering an unusable form.

For native ID-Porten onboarding without email, leave the dedicated organization's
domain list empty. An organization with domains uses email-domain matching for
automatic membership; a user without email cannot satisfy that gate.

The 26.8.2 trusted/verified email restriction on `idp-auto-link` applies when the
existing account was matched by email. It does not impose an email requirement on
username-based matches. Already-linked identities skip that first broker login
step. See the [auto-link implementation](https://github.com/keycloak/keycloak/blob/26.8.2/services/src/main/java/org/keycloak/authentication/authenticators/broker/IdpAutoLinkAuthenticator.java)
and [ID-Porten configuration](../../realms/fint/config/keycloak/identity-providers/id-porten.md#organization-onboarding-without-email).

## Migration procedure

Before upgrading a populated environment:

1. Back up the database and export the relevant configuration.
2. Inventory organization–IDP associations, `kc.org.domain` values, and domain exclusions.
3. Collect each organization's legacy `ANY` aliases into one comma-separated
   `SCIM_LINK_IDP_ANY` value before Keycloak removes the legacy setting.
4. Deploy the compatible provider code together with the Keycloak upgrade.
5. For no-email ID-Porten onboarding, remove placeholder domains from the dedicated
   organization. Review native auto-membership and membership-type settings;
   new links default to unmanaged membership.
6. Verify migrated domain mappings, routing exclusions, and organization–IDP links.
   For fresh imports, configure native domain mappings directly rather than relying
   on legacy `kc.org.domain` settings.
7. Compare federated links before and after provisioning representative users,
   including outside-domain users covered by ANY and users matched by native domains.
8. Check broker login, SSO, and no-email onboarding before resuming normal provisioning.

The integration suite's `ProvisionedTest` covers ANY linking on user creation and
preservation after UPN changes for both single- and multiple-alias configurations.
