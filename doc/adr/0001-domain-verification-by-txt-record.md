# ADR 0001 - A domain is verified by a TXT record

- Status: accepted
- Date: 2026-09-22
- Related: [GLOSSARY.md](../architecture/GLOSSARY.md) (domain, domain verification, verification
  record), [SECURITY.md](../reviews/SECURITY.md) (S1)

## Context

A tenant registers a domain by its name. Before this decision the name was unique across all
tenants from the registration, and a page was served on the domain as soon as the tenant assigned
it. Nothing proved that the tenant controls the name. A tenant could register a domain that another
tenant owns, block the owner, and serve a page on the host when the owner pointed the DNS at the
platform.

The address records of a name do not prove control: the owner can point the name at the platform
before another tenant registers it, and then each of them passes that check.

## Decision

1. A domain is **pending** from its creation and **verified** after the proof. The state is a
   column on the domain row, not an entity status, because a status job writes the status table
   on each run and the state must be atomic with the uniqueness index.
2. The proof is a TXT record on a label below the domain, `_blcks-verification.<domain>`, with the
   value `blcks-verification=<token>`. The token is a random value that blcks makes once for each
   domain. Only the owner of the zone can publish the record. A label of its own keeps the record
   off a name that carries a CNAME and off the apex.
3. A tenant registers a name once, and a name is verified for one tenant at most. A pending domain
   in one tenant does not block another tenant from registering the same name. Two partial unique
   indexes hold this. The partial index on the verified rows decides the race when two tenants
   verify the same name at the same time.
4. Only a verified domain is assigned to a page, and only a verified domain is routed by the
   proxy. The assignment refuses a pending domain, and the proxy leaves a pending domain out as a
   backstop for rows from before this decision.
5. Verification is never revoked by blcks. A tenant that loses the zone keeps the domain until the
   tenant or the platform admin deletes it.
6. The platform admin can mark a domain verified without the record, for a domain the admin knows
   the tenant controls. The rows from before this decision are pending and are verified this way,
   or by the tenants.

## Consequences

- The `NAME_TAKEN` answer of the domain create names only verified domains. A verified domain is
  public through the page that is served on it and through its own TXT record.
- A tenant has to publish two kinds of records: the TXT record for the proof, and the address
  records so that the domain is reachable. The address records feed the health of the domain and
  are not part of the proof.
- The backend reads TXT records through the JDK's DNS provider, because `InetAddress` answers
  address records only.
- Every domain that existed before this decision is not served until it is verified again.
