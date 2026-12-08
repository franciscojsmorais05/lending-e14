# Lending System — C4, current

The diagrams are the ones from Session 6, kept up to date with the code. They render on GitHub.

## Level 1 — System context

```mermaid
flowchart LR
    staff["Lending staff<br/>(person, F)<br/>records handovers and returns,<br/>checks equipment state"]
    student["Student<br/>(person, H)<br/>may use the system directly<br/>in a later release"]
    lending["Lending System<br/>(software system)<br/>reservations, issues, returns,<br/>equipment state"]
    planning["Planning Office System<br/>(external system, F)<br/>class timetable and<br/>confirmation status"]

    staff -->|"issues and returns items"| lending
    student -.->|"H: reservation requests"| lending
    lending -->|"asks the status of a named class;<br/>no answer = status unknown, never 'not confirmed'"| planning
```

## Level 2 — Containers

```mermaid
flowchart LR
    staff["Lending staff"]
    subgraph lendingSystem["Lending System"]
        web["Web App<br/>(container, D)<br/>shows results, refusal reasons<br/>and 'class status unknown'"]
        backend["Backend: Lending Application<br/>(Java 17, Spring Boot, one modular application, ADR 001)<br/>modules: catalog, issues<br/>REST: POST /issues, POST /issues/{id}/return"]
        db[("Database<br/>(PostgreSQL 16)<br/>items, issues, staff approvals,<br/>idempotency records")]
    end
    planning["Planning Office System"]

    staff --> web
    web -->|"JSON over HTTPS,<br/>Idempotency-Key header"| backend
    backend -->|"JDBC, one transaction per request"| db
    backend -->|"class status"| planning
```

What exists in this repository: the Backend (catalog and issues modules) and the Database schema. The Web App and the Planning Office link are not built in the E-14 slice.
