# Database ER Diagram

Generated from `db.changelog-master.yaml`.

```mermaid
erDiagram
    tenants ||--o{ resource_groups : "tenant"
    tenants ||--o{ environments : "tenant"
    resource_groups ||--o{ services : "resource_group"
    environments ||--o{ deployments : "environment"
    services ||--o{ deployments : "service"
    deployments ||--o{ deployments : "superseded_by"
    configuration_values ||--o{ configuration_values : "parent"

    users {
        uuid id PK
        varchar name
        varchar keycloak_sub UK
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
        timestamp deleted
        timestamp cleaned
        timestamp created
        timestamp updated
    }

    services {
        uuid id PK
        varchar resource_id UK
        varchar name
        varchar type
        uuid resource_group FK
        timestamp created
        timestamp updated
        timestamp deleted
    }

    deployments {
        uuid id PK
        varchar resource_id UK
        uuid environment FK
        uuid service FK
        int service_version
        uuid superseded_by FK
        timestamp deleted
        timestamp cleaned
        timestamp created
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
```

## Notes

- `entity_health` and `entity_status` carry an `entity` UUID but no declared foreign
  key — they reference business entities polymorphically.
- `configuration_values.entity` is likewise an undeclared polymorphic reference;
  only its self-referential `parent` FK is enforced.
- `users` has no FK relationships in the schema.
