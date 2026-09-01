# Architecture Inventory

This directory records the current shape of the blcks application: what exists, where it lives, and which component owns
it. It is deliberately not a history or rationale document.

- Cross-cutting decisions and their consequences live in the
  [Architecture Decision Records](../adr/INDEX.md).
- Feature behaviour and feature-specific design live in the
  [Feature Decision Records](../fdr/INDEX.md).
- Canonical terminology lives in the [glossary](../GLOSSARY.md).

## Inventories

| Category                       | Contents                          |
|--------------------------------|-----------------------------------|
| [STORAGE.md](STORAGE.md)       | Machine storage layout            |
| [FRONTEND.md](FRONTEND.md)     | Frontend conventions and patterns |
| [CODE.md](CODE.md)             | Generic code conventions          |

## Inventory rules

- Record current runtime facts, not migration archaeology or design rationale.
- Link to the authoritative source files and relevant ADRs or FDRs.
- Put feature semantics in an FDR and public API details in openapi docs; do not reproduce either here.
