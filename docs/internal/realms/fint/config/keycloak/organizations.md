# Organizations

[Back: Keycloak](README.md)

Configuration of a single **Organization**.

This configuration is based on a single County organization and serves as a template.
Some settings may differ depending on the vendor or specific integration.

## Settings

| Setting      | Value / Guidance                                                         |
| ------------ | ------------------------------------------------------------------------ |
| Name         | Example: `Novari IKS`                                                    |
| Alias        | Lowercase. Use `-` for multi-word names (example: `novari-iks`)          |
| Domains      | Add domains and map each to its IDP where domain-based routing is needed |
| Redirect URL | Not specified                                                            |
| Description  | Any                                                                      |

## Attributes

### SCIM attributes

Required for **SCIM integration**.

| Attribute                  | Value / Guidance                                                                |
| -------------------------- | ------------------------------------------------------------------------------- |
| `SCIM_EXTERNAL_JWKS_URI`   | Vendor specific                                                                 |
| `SCIM_EXTERNAL_AUDIENCE`   | Vendor specific                                                                 |
| `SCIM_LINK_IDP`            | `true` / `false`                                                                |
| `SCIM_LINK_IDP_ANY`        | Optional comma-separated list of linked IDP aliases that match any valid UPN domain |
| `SCIM_EXTERNAL_ISSUER`     | Vendor specific                                                                 |
| `SCIM_AUTHENTICATION_MODE` | `EXTERNAL`                                                                      |

### Organization-specific attributes

| Attribute             | Description                            |
| --------------------- | -------------------------------------- |
| `TENANT_ID`           | Tenant identifier for the organization |
| `ORGANIZATION_ID`     | Internal organization identifier       |
| `ORGANIZATION_NUMBER` | Official organization number           |

## Identity providers

Associated Identity Providers (IDPs) must be linked to the organization.

| Setting     | Value                                   |
| ----------- | --------------------------------------- |
| Linked IDPs | Link relevant IDPs for the organization |

### Domain-based SCIM linking

In the organization's Domains tab, map each relevant
domain to a linked IDP using Keycloak's native domain configuration.

An exact domain such as `telemark.no` matches that domain only. A wildcard such as
`*.telemark.no` matches the base domain and its subdomains. A domain without an IDP
mapping does not participate in SCIM linking.

### Linking regardless of UPN domain

Add `SCIM_LINK_IDP_ANY` in the organization's Attributes tab as a single
comma-separated string of **IDP aliases**, for example
`entra-telemark,entra-telemark-alt`. Multiple attribute values are rejected.
Keycloak realm exports still wrap this one string in an attribute array.

Example organization attributes in a realm export:

```json
{
  "SCIM_LINK_IDP": ["true"],
  "SCIM_LINK_IDP_ANY": ["entra-telemark,entra-telemark-alt"]
}
```

Both IDPs must already be linked to this organization. They qualify for SCIM linking
even when the UPN is `alice@outside.example` and that domain is not registered on
the organization. Aliases are trimmed and deduplicated; empty entries are ignored and alias case is preserved.
Update the attribute if an IDP alias is renamed.

Native domain matches and ANY aliases are combined, with duplicate aliases linked
only once. For example, `telemark.no` mapped to `entra-telemark`, combined with
`SCIM_LINK_IDP_ANY=entra-common`, links a user with UPN `alice@telemark.no` to
both IDPs. A user with UPN `alice@outside.example` is linked only to `entra-common`.
Both aliases in this example must refer to IDPs linked to the same organization.

### Skipping and reconciling links

- If `SCIM_LINK_IDP` is absent or false, provisioning leaves existing IDP links untouched.
- If there are neither ANY aliases nor mapped domains, provisioning skips linking
  and unlinking. An empty configuration is allowed.
- A missing or malformed UPN, or a missing external ID, also skips reconciliation.
  ANY does not remove those prerequisites. A user can have no email and still link
  through SCIM when a valid UPN and external ID are supplied.
- With a configured linking policy, POST, PUT, and PATCH add missing matching links
  and remove nonmatching links only for IDPs linked to this organization. Links to
  IDPs outside the organization are preserved.
- An ANY alias or mapped domain referencing an IDP not linked to this organization
  is a configuration error. Reconciliation rejects it before modifying links.

SCIM uses `externalId` as the external user ID on each federated link. Changing UPN
does not remove ANY links. Changing linking policy can remove links on a subsequent
SCIM request, so review configuration changes before resuming provisioning.

These settings control SCIM link reconciliation; they do not grant organization
membership or client access. See [user provisioning](../../processes/provisioning.md)
and the [26.8 migration notes](../../../../global/breaking-changes/keycloak-26.8.md).
