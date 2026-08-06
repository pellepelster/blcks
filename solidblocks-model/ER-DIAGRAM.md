# Database ER Diagram

Generated from [`db.changelog-master.yaml`](src/main/resources/db/changelog/db.changelog-master.yaml) (changeset `1-create-schema`).

## Entity relationships

Zero-or-one (`o|`) markers on the parent side mean the foreign key is nullable; relationship labels name the FK column.

```mermaid
erDiagram
  tenants {
    uuid id PK
    varchar(12) resource_id UK
    varchar(256) name UK
    timestamptz created
    timestamptz updated "nullable"
  }
  users {
    uuid id PK
    varchar(256) name "unique per tenant"
    varchar(256) keycloak_sub UK
    uuid tenant FK
    timestamptz created
  }
  resource_groups {
    uuid id PK
    varchar(12) resource_id UK
    varchar(256) name "unique per tenant"
    uuid tenant FK
    timestamptz created
    timestamptz updated "nullable"
  }
  environments {
    uuid id PK
    varchar(12) resource_id UK
    varchar(256) name "unique per tenant"
    boolean public_default "max one per tenant"
    uuid tenant FK
    timestamptz created
    timestamptz updated "nullable"
  }
  services {
    uuid id PK
    varchar(12) resource_id UK
    varchar(256) name "unique per group while not deleted"
    varchar(256) type
    uuid resource_group FK
    timestamptz created
    timestamptz updated "nullable"
    timestamptz deleted "nullable, soft delete"
  }
  providers {
    uuid id PK
    varchar(256) name UK
    varchar(256) type
    timestamptz created
    timestamptz updated "nullable"
  }
  server_types {
    uuid id PK
    varchar(256) name "unique per provider"
    uuid provider FK
    int cpus
    bigint memory
    bigint disk_size
    varchar(256) disk_type
    timestamptz created
    timestamptz updated "nullable"
  }
  servers {
    uuid id PK
    varchar(12) resource_id UK
    varchar(256) name
    uuid server_type FK
    uuid tenant FK "nullable, XOR environment"
    uuid environment FK "nullable, XOR tenant"
    uuid deployment FK "nullable"
    varchar(64) ip_address_v4 "nullable"
    varchar(64) ip_address_v6 "nullable"
    timestamptz created
    timestamptz updated "nullable"
  }
  deployments {
    uuid id PK
    varchar(12) resource_id UK
    uuid environment FK
    uuid service FK
    int version "nullable"
    uuid superseded_by FK "nullable, deferred self-ref"
    timestamptz created
    timestamptz updated "nullable"
  }
  service_links {
    uuid id PK
    uuid service FK
    uuid linked_service FK "unique pair with service"
  }
  service_link_variables {
    uuid id PK
    uuid link FK
    varchar(256) name "unique per link"
    varchar(256) alias "nullable"
  }
  activity_log {
    uuid id PK
    uuid tenant FK "nullable"
    uuid resource_group FK "nullable"
    uuid environment FK "nullable"
    uuid service FK "nullable"
    uuid deployment FK "nullable"
    uuid server FK "nullable"
    uuid actor FK "nullable, references users"
    clob line
    timestamptz timestamp
    varchar(16) severity
  }
  secrets {
    uuid id PK
    varchar(256) name "unique per scope while active"
    uuid environment FK "nullable, exactly one scope set"
    uuid server FK "nullable, exactly one scope set"
    uuid provider FK "nullable, exactly one scope set"
    int generation "unique per scope and name"
    clob ciphertext
    clob salt
    int key_version
    timestamptz retired "nullable"
    timestamptz created
    timestamptz updated "nullable"
  }

  tenants ||--o{ users : "tenant"
  tenants ||--o{ resource_groups : "tenant"
  tenants ||--o{ environments : "tenant"
  resource_groups ||--o{ services : "resource_group"
  providers ||--o{ server_types : "provider"
  server_types ||--o{ servers : "server_type"
  tenants |o--o{ servers : "tenant"
  environments |o--o{ servers : "environment"
  deployments |o--o{ servers : "deployment"
  environments ||--o{ deployments : "environment"
  services ||--o{ deployments : "service"
  deployments |o--o{ deployments : "superseded_by"
  services ||--o{ service_links : "service"
  services ||--o{ service_links : "linked_service"
  service_links ||--o{ service_link_variables : "link"
  tenants |o--o{ activity_log : "tenant"
  resource_groups |o--o{ activity_log : "resource_group"
  environments |o--o{ activity_log : "environment"
  services |o--o{ activity_log : "service"
  deployments |o--o{ activity_log : "deployment"
  servers |o--o{ activity_log : "server"
  users |o--o{ activity_log : "actor"
  environments |o--o{ secrets : "environment"
  servers |o--o{ secrets : "server"
  providers |o--o{ secrets : "provider"
```

## Standalone tables

`configuration_values`, `entity_health` and `entity_status` reference owning entities polymorphically through a plain `entity` UUID column — deliberately without a foreign key. `shedlock` is infrastructure for scheduled-job locking.

```mermaid
erDiagram
  configuration_values {
    uuid id PK
    uuid entity "nullable, polymorphic, NULL means global"
    varchar(256) name "nullable"
    int version "unique per entity and name"
    jsonb config_value "nullable"
    timestamptz timestamp
  }
  entity_health {
    uuid id PK
    uuid entity "polymorphic"
    varchar(256) status
    timestamptz timestamp
  }
  entity_status {
    uuid id PK
    uuid entity "polymorphic"
    varchar(256) status
    timestamptz timestamp
  }
  shedlock {
    varchar(64) name PK
    varchar(255) locked_by
    timestamp lock_until
    timestamp locked_at
  }
```

## Constraints the notation can't show

- **`servers` — tenant XOR environment**: `chk_servers_tenant_xor_environment` — a server is unassigned (both NULL), tenant-assigned, or environment-assigned (tenant derived via `environments.tenant`), never both.
- **`secrets` — exactly one scope**: `check_secrets_single_scope` — `num_nonnulls(environment, server, provider) = 1`; unlike `activity_log`, multi-scope rows are never legitimate.
- **`environments` — one public default per tenant**: partial unique index `idx_environments_tenant_public_default` on `(tenant) WHERE public_default`.
- **`deployments` — one active per service & environment**: partial unique index on `(service, environment) WHERE superseded_by IS NULL`; the `superseded_by` self-FK is deferrable and initially deferred so a new deployment can be referenced before its row is inserted.
- **`services` — name unique among live rows**: partial unique index on `(resource_group, name) WHERE deleted IS NULL`; soft-deleted services free up their name.
- **`secrets` — one active generation per scope**: `idx_secrets_scope_active` on `(name, environment, server, provider) NULLS NOT DISTINCT WHERE retired IS NULL`, plus a generation-uniqueness backstop against concurrent rotations.
- **`configuration_values` — versioned per scope**: unique index on `(entity, name, version) NULLS NOT DISTINCT`, covering global values (`entity IS NULL`) and unnamed marker rows.
- **`entity_health` / `entity_status` — latest-row indexes**: composite indexes on `(entity, timestamp DESC, id DESC)` matching the latest-row-per-entity window sort.
- **`shedlock` — PK on `name` only**: shedlock's `JdbcLockProvider` treats a duplicate-key failure as "already locked"; a composite key with `locked_by` would let two instances hold the same lock.
