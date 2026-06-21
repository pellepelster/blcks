# Database ER Diagram

Generated from `db.changelog-master.yaml`.

```mermaid
erDiagram
    tenants ||--o{ users : "tenant"
    tenants ||--o{ resource_groups : "tenant"
    tenants ||--o{ environments : "tenant"
    resource_groups ||--o{ services : "resource_group"
    services ||--o{ services : "superseded_by"
    services ||--o{ service_links : "service"
    services ||--o{ service_links : "linked_service"
    environments ||--o{ deployments : "environment"
    services ||--o{ deployments : "service"
    deployments ||--o{ deployments : "superseded_by"
    providers ||--o{ server_types : "provider"
    server_types ||--o{ servers : "server_type"
    tenants ||--o{ servers : "tenant"
    environments ||--o{ servers : "environment"
    configuration_values ||--o{ configuration_values : "parent"

    users {
        uuid id PK
        varchar name
        varchar keycloak_sub UK
        uuid tenant FK
    }

    configuration_values {
        uuid id PK
        uuid entity
        int version
        varchar name
        timestamp timestamp
        clob config_value
        uuid parent FK
    }

    tenants {
        uuid id PK
        varchar resource_id UK
        varchar name UK
        timestamp created
        timestamp updated
        timestamp deleted
    }

    resource_groups {
        uuid id PK
        varchar resource_id UK
        varchar name
        uuid tenant FK
        timestamp created
        timestamp updated
        timestamp deleted
    }

    environments {
        uuid id PK
        varchar resource_id UK
        boolean public_default
        varchar name
        uuid tenant FK
        clob ssh_private_key
        clob ssh_private_key_salt
        clob ssh_public_key
        timestamp created
        timestamp updated
        timestamp deleted
        timestamp cleaned
    }

    services {
        uuid id PK
        varchar resource_id UK
        varchar name
        varchar type
        int version
        uuid superseded_by FK
        uuid resource_group FK
        timestamp created
        timestamp updated
        timestamp deleted
    }

    service_links {
        uuid service PK,FK
        uuid linked_service PK,FK
    }

    deployments {
        uuid id PK
        varchar resource_id UK
        uuid environment FK
        uuid service FK
        int service_version
        uuid superseded_by FK
        timestamp created
        timestamp updated
        timestamp deleted
        timestamp cleaned
    }

    entity_health {
        uuid id PK
        uuid entity
        varchar status
        timestamp timestamp
    }

    entity_status {
        uuid id PK
        uuid entity
        varchar status
        timestamp timestamp
    }

    providers {
        uuid id PK
        varchar name UK
        varchar type
        timestamp created
        timestamp updated
        timestamp deleted
    }

    server_types {
        uuid id PK
        varchar name
        uuid provider FK
        int cpus
        bigint memory
        bigint disk_size
        varchar disk_type
        timestamp created
        timestamp updated
        timestamp deleted
    }

    servers {
        uuid id PK
        varchar resource_id UK
        uuid server_type FK
        uuid tenant FK
        uuid environment FK
        timestamp created
        timestamp updated
        timestamp deleted
    }
```

## Notes

- `entity_health` and `entity_status` carry an `entity` UUID but no declared foreign
  key — they reference business entities polymorphically.
- `configuration_values.entity` is likewise an undeclared polymorphic reference;
  only its self-referential `parent` FK is enforced.
- `services` is versioned: each update inserts a new row and chains the previous one
  through the self-referential `superseded_by` FK; the current version is the row
  where `superseded_by IS NULL`. A Postgres-only partial unique index enforces
  `(resource_group, name)` uniqueness among current, non-deleted rows.
- `server_types.name` is unique per `provider` (`idx_server_types_provider_name`), so the
  same server type name may exist under different providers.
