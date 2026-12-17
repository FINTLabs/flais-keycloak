# User provisioning

[Back: Processes](README.md)

How SCIM creates and updates users in FINT.

## User creation

For organizations using SCIM, users must be provisioned before their first login.
First broker login is rejected if no matching local account exists or the account
lacks the `scim-managed` realm role required by the flow. This flow does not create users.

SCIM supplies the attributes, such as `employeeId` and `studentNumber`. The provisioned user
is associated with an organization. SCIM does not create the organization.

When `SCIM_LINK_IDP=true`, provisioning also links the user to IDPs selected by
native organization domain mappings and `SCIM_LINK_IDP_ANY`. Matching uses the
UPN domain. ANY qualify for any valid UPN domain, including one outside
the organization's configured domains. Links use the supplied `externalId`.

## User updates

SCIM updates are treated as authoritative. Attributes supplied by SCIM overwrite
existing values on the user.

POST, PUT, and PATCH reconcile IDP links when linking is enabled. A UPN change can change domain-matched links. ANY links
remain selected regardless of the new valid UPN domain. Nonmatching links are
removed only for IDPs belonging to the current organization.

If linking is disabled, both the ANY list and mapped domain list are empty, or the
user lacks a valid UPN or external ID, existing links remain untouched.

## Role updates

If roles are supplied, they replace the existing application role values.
If roles are omitted, existing role values remain unchanged.

The original SCIM role payload is stored in `rawRoles`, and the role `value`
entries are stored in `roles`.
