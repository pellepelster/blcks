# Architecture Inventory

This directory records the current shape of the blcks application: what exists, where it lives, and which component owns
it. It is deliberately not a history or rationale document.

- Cross-cutting decisions and their consequences live in the
  [Architecture Decision Records](../adr/INDEX.md).
- Canonical terminology lives in the [glossary](../GLOSSARY.md).
- The names blcks gives to what it makes outside its database live in
  [naming.md](../naming.md).

## Inventories

| Category                       | Contents                          |
|--------------------------------|-----------------------------------|
| [STORAGE.md](STORAGE.md)       | Machine storage layout            |
| [FRONTEND.md](FRONTEND.md)     | Frontend conventions and patterns |
| [CODE.md](CODE.md)             | Generic code conventions          |

## Inventory rules

- Record current runtime facts, not migration archaeology or design rationale.
- Link to the authoritative source files and the relevant ADRs.
- Put public API details in the openapi docs; do not reproduce them here.
