# ADR 001 — One modular application for the first release

Status: Accepted (proposed in Session 6, confirmed by sessions 8–12). Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.

**Context.** One team builds the first release of the Lending System. The Planning Office System stays separate and sometimes does not respond.

**Options.** A: one application with modules, released together. B: two separate services with their own code and release, talking over the network.

**Decision.** Option A. The backend has the modules `catalog` and `issues` in one Spring Boot application with one PostgreSQL database.

**Why.** One team and a first release: one application is simpler to build, test and deploy, with no network calls between services. The module boundary is still enforced in code by `ModuleBoundaryTest` (ArchUnit): issues may only use the public contract of the catalog.

**Cost.** A serious error in one module can take the whole application down, and changing one module means releasing everything.

**Revisit when** two independent teams need to release separately.
