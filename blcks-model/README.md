# blcks-model

The data model of blcks: the Liquibase changelog, the jOOQ classes that are generated from it, and
the entities and repositories.

## Entity relationship diagram

This diagram shows the tables, the columns and the foreign keys of
[db.changelog-master.yaml](src/main/resources/db/changelog/db.changelog-master.yaml). The changelog
is the source of truth. Update the diagram when you change the changelog.

```mermaid
erDiagram
    activity_log |o--o{ activity_log : "parent"
    activity_log ||--o{ activity_log : "root"
    artifacts ||--o{ service_artifacts : "artifact"
    deployments |o--o{ activity_log : "deployment"
    deployments ||--o{ deployment_instances : "deployment"
    deployments ||--o{ deployment_secrets : "deployment"
    deployments |o--o{ deployments : "superseded_by"
    deployments ||--o{ takeouts : "deployment"
    domains |o--o{ activity_log : "domain"
    domains ||--o| service_domains : "domain"
    environments |o--o{ activity_log : "environment"
    environments ||--o{ deployments : "environment"
    environments |o--o{ secrets : "environment"
    environments |o--o{ servers : "environment"
    environments ||--o{ service_domains : "environment"
    environments ||--o{ service_environments : "environment"
    providers |o--o{ secrets : "provider"
    providers ||--o{ server_types : "provider"
    resource_groups |o--o{ activity_log : "resource_group"
    resource_groups ||--o{ services : "resource_group"
    server_types ||--o{ servers : "server_type"
    servers |o--o{ activity_log : "server"
    servers ||--o{ deployment_instances : "server"
    servers |o--o{ secrets : "server"
    servers ||--o{ server_syft_reports : "server"
    servers ||--o| service_environment_servers : "server"
    service_configurations ||--o{ deployments : "service, version"
    service_configurations ||--o{ service_artifacts : "service, version"
    service_configurations ||--o{ service_links : "service, version"
    service_configurations ||--o| services : "id, version (current)"
    service_environment_servers |o--o{ secrets : "service_environment_server"
    service_environments ||--o{ deployments : "service, environment"
    service_environments |o--o{ secrets : "service_environment"
    service_environments ||--o{ service_environment_servers : "service_environment"
    services |o--o{ activity_log : "service"
    services ||--o{ artifacts : "service"
    services ||--o{ deployments : "service"
    services |o--o{ secrets : "service"
    services ||--o{ service_artifacts : "service"
    services ||--o{ service_configurations : "service"
    services ||--o{ service_domains : "service"
    services ||--o{ service_environments : "service"
    services ||--o{ service_links : "service"
    services ||--o{ service_links : "target"
    tenants |o--o{ activity_log : "tenant"
    tenants ||--o{ connect_devices : "tenant"
    tenants ||--o{ domains : "tenant"
    tenants ||--o{ environments : "tenant"
    tenants ||--o{ resource_groups : "tenant"
    tenants |o--o{ servers : "tenant"
    tenants ||--o{ users : "tenant"
    users |o--o{ activity_log : "actor"

    shedlock {
        varchar(64) name PK
        varchar(255) locked_by
        timestamp lock_until
        timestamp locked_at
    }
    tenants {
        uuid id PK
        varchar(12) resource_id UK
        varchar(256) name UK
        bigint logs_account_id UK
        timestamptz deletion_requested
        timestamptz deleted
        timestamptz created
        timestamptz updated
    }
    users {
        uuid id PK
        varchar(12) resource_id UK
        varchar(256) name
        varchar(256) keycloak_sub UK
        timestamptz created
        uuid tenant FK
    }
    resource_groups {
        uuid id PK
        varchar(12) resource_id UK
        varchar(256) name
        uuid tenant FK
        timestamptz created
        timestamptz updated
    }
    environments {
        uuid id PK
        varchar(12) resource_id UK
        bigint logs_project_id UK
        boolean public_default
        varchar(256) name
        uuid tenant FK
        timestamptz deletion_requested
        timestamptz deleted
        timestamptz created
        timestamptz updated
    }
    entity_health {
        uuid id PK
        uuid entity
        varchar(256) status
        timestamptz timestamp
    }
    services {
        uuid id PK
        varchar(12) resource_id UK
        varchar(256) name
        varchar(256) type
        int version FK
        uuid resource_group FK
        uuid tenant
        timestamptz created
        timestamptz updated
        timestamptz deleted
    }
    providers {
        uuid id PK
        varchar(256) name UK
        varchar(256) type
        varchar(256) description
        timestamptz created
        timestamptz updated
    }
    domains {
        uuid id PK
        varchar(256) name UK
        varchar(12) resource_id UK
        uuid tenant FK
        timestamptz created
        timestamptz updated
    }
    server_types {
        uuid id PK
        varchar(256) name
        uuid provider FK
        int cpus
        bigint memory
        bigint disk_size
        varchar(256) disk_type
        timestamptz created
        timestamptz updated
    }
    servers {
        uuid id PK
        varchar(12) resource_id UK
        varchar(256) name
        uuid server_type FK
        uuid tenant FK
        uuid environment FK
        timestamptz deletion_requested
        timestamptz deleted
        timestamptz created
        timestamptz updated
        varchar(64) ip_address_v4
        varchar(64) ip_address_v6
        timestamptz wireguard_peers_applied
        varchar(64) private_ip
    }
    service_environments {
        uuid id PK
        varchar(12) resource_id UK
        uuid service FK
        uuid environment FK
        uuid tenant
        timestamptz created
        timestamptz updated
    }
    service_environment_servers {
        uuid id PK
        uuid service_environment FK
        uuid server FK, UK
        varchar(64) role
        int index
        timestamptz created
        timestamptz updated
    }
    deployments {
        uuid id PK
        varchar(12) resource_id UK
        uuid environment FK
        uuid service FK
        int version FK
        uuid superseded_by FK
        uuid tenant
        timestamptz deletion_requested
        timestamptz deleted
        timestamptz created
        timestamptz updated
    }
    deployment_instances {
        uuid id PK
        varchar(12) resource_id UK
        uuid deployment FK
        uuid server FK
        varchar(64) role
        int index
        timestamptz created
        timestamptz updated
    }
    deployment_secrets {
        uuid deployment PK, FK
        varchar(256) name PK
        int generation
        timestamptz created
    }
    entity_status {
        uuid id PK
        uuid entity
        varchar(256) status
        timestamptz timestamp
    }
    activity_log {
        uuid id PK
        uuid tenant FK
        uuid resource_group FK
        uuid environment FK
        uuid service FK
        uuid deployment FK
        uuid server FK
        uuid domain FK
        uuid actor FK
        clob line
        timestamptz timestamp
        varchar(16) severity
        uuid parent FK
        uuid root FK
    }
    secrets {
        uuid id PK
        varchar(256) name
        uuid environment FK
        uuid server FK
        uuid provider FK
        uuid service FK
        uuid service_environment FK
        uuid service_environment_server FK
        int generation
        clob ciphertext
        clob salt
        int key_version
        timestamptz retired
        timestamptz created
        timestamptz updated
    }
    takeouts {
        uuid id PK
        varchar(12) resource_id UK
        uuid deployment FK
        boolean pending
        bigint size_bytes
        varchar(64) sha256
        text error
        timestamptz created
        timestamptz started
        timestamptz finished
        timestamptz updated
    }
    artifacts {
        uuid id PK
        varchar(12) resource_id UK
        varchar(64) name
        uuid service FK
        int generation
        varchar(255) filename
        varchar(255) content_type
        bigint size_bytes
        varchar(64) sha256
        timestamptz created
        varchar(16) format
        varchar(1024) entry_point
    }
    service_configurations {
        uuid service PK, FK
        int version PK
        jsonb document
        timestamptz created
    }
    service_artifacts {
        uuid service PK, FK
        uuid artifact PK, FK
        int version PK, FK
        timestamptz created
    }
    ansible_events {
        uuid id PK
        varchar(64) deployment_resource_id
        varchar(64) provisioner_run_resource_id
        jsonb event
        timestamptz created
    }
    server_syft_reports {
        uuid id PK
        uuid server FK
        varchar(16) type
        jsonb report
        timestamptz report_created
        timestamptz created
    }
    service_links {
        uuid service PK, FK
        int version PK, FK
        uuid target PK, FK
        uuid tenant
        timestamptz created
    }
    connect_devices {
        uuid id PK
        varchar(256) name
        varchar(12) resource_id
        uuid tenant FK
        varchar(64) public_key
        varchar(45) address
        timestamptz created
        timestamptz last_seen
    }
    service_domains {
        uuid domain PK, FK
        uuid service FK
        uuid environment FK
        uuid tenant
        timestamptz created
    }
```
