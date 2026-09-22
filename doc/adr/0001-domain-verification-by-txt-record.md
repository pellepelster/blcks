# ADR 0001 - A domain is verified by a TXT record

- Status: accepted
- Date: 2026-09-22
- Related: [SECURITY-REST.md](../reviews/SECURITY-REST.md) (S1)

## Context

A domain was unique across all tenants from its registration, and a page was served on it as soon
as the tenant assigned it. Nothing proved that the tenant controls the name. A tenant could
register a domain that another tenant owns, block the owner, and serve a page on the host.

The address records do not prove control: the owner can point the name at the platform before
another tenant registers it, and then both pass that check.

## Decision

1. A domain is **pending** from its creation and **verified** after the proof. The state is a
   column on the domain row, so that it is atomic with the uniqueness index.
2. The proof is a TXT record `_blcks-verification.<domain>` with the value
   `blcks-verification=<token>`, where the token is a random value that blcks makes once for
   each domain. Only the owner of the zone can publish it. The label of its own keeps the record
   off a CNAME and off the apex.
3. A tenant registers a name once, and a name is verified for one tenant at most. A pending domain
   does not block another tenant. Two partial unique indexes hold this, and the one over the
   verified rows decides a race.
4. Only a verified domain is assigned to a page and routed by the proxy. The proxy also leaves a
   pending domain out that a row from before this decision assigns.
5. Verification is a one-time proof. blcks does not read the record again and never revokes the
   state; a tenant that loses the zone keeps the domain until it is deleted.
6. The platform admin can mark a domain verified without the record. The rows from before this
   decision are pending and are verified this way, or by their tenants.

## Consequences

- `NAME_TAKEN` names only verified domains, which are public through the page served on them.
- A tenant publishes the TXT record for the proof and the address records for the traffic. The
  address records feed the health of the domain, not the proof.
- TXT records are read through dnsjava, because `InetAddress` answers address records only.
- Every domain from before this decision is not served until it is verified again.
