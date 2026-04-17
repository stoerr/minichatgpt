# ADR-002: H2 Embedded Database for Persistence

**Status:** Proposed (Pending Confirmation)
**Date:** 2026-04-17
**Triggered by:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #1: H2 as persistence store
**Assumed H2 Version:** H2 2.x (note: `.mv.db` files from H2 v1.x are not directly compatible with v2.x; migration via export/re-import required)

---

## Context

The application requires persistent storage of conversation state, messages, documents, and metadata. Early decisions chose to use an embedded H2 database rather than an external database server (PostgreSQL, MySQL) or an alternative embedded approach (SQLite, file-based document store).

**Key Facts:**
- Application is single-user, deployed locally or on a VPS.
- H2 is configured in PostgreSQL compatibility mode (`MODE=PostgreSQL`) to allow familiar SQL syntax and potential future migration to PostgreSQL.
- Prior version of the project used SQLite; migration to H2 suggests deliberate choice for different tradeoffs.
- No separate database service is required; the database file resides in `APP_DATA_PATH` (default: `./data/minichatgpt.mv.db`).

**Design Drivers (from Q-1 resolution):**
- **Lightweight operation:** embedded database avoids external infrastructure and deployment complexity.
- **Simplified operations:** no separate database service to manage, back up, or monitor.

---

## Decision

**Use H2 as the embedded, persistent storage engine for all application data.**

H2 is configured in PostgreSQL compatibility mode (`MODE=PostgreSQL`) to support PostgreSQL-compatible SQL syntax and enable potential future migration to an external PostgreSQL database.

---

## Consequences

### Positive
- **Zero external infrastructure:** no separate database service; simplifies deployment and operations.
- **Single JAR deployment:** entire application (code + database) can be deployed as a single executable JAR.
- **PostgreSQL compatibility mode:** SQL code is compatible with PostgreSQL, enabling future migration if needed (to support multi-user or distributed deployment).
- **ACID transactions:** H2 supports transactions, ensuring data consistency.

### Negative
- **Limited concurrency:** H2's embedded mode has limited support for concurrent connections from multiple processes. Only one process can reliably write to the database at a time.
- **No multi-user support:** H2 in embedded mode is not suitable for multi-user/multi-process deployments (e.g., horizontal scaling with multiple instances).
- **Proprietary backup:** H2 uses a proprietary file format (`*.mv.db`). Backing up requires copying the file; no standard SQL dump/restore tools.
- **Version lock-in:** if the application later needs to migrate to PostgreSQL (for multi-user support), schema and SQL dialect compatibility must be maintained.

### Neutral
- **Performance characteristics:** H2 performance is acceptable for single-user, moderate data volumes. Not suitable for high-throughput OLTP or large datasets.

---

## Arc42 Impact

| Section | Impact |
|---------|--------|
| §04 Solution Strategy | H2 choice is part of the "lightweight, embedded deployment" design driver. |
| §05 Building Block View | Data persistence layer uses H2 via JPA/Hibernate; repository pattern abstracts the database layer. |
| §07 Deployment View | H2 database file is part of the deployment artifact; backup strategy depends on file copying. |
| §08 Crosscutting Concepts | Transaction management, schema versioning (Flyway), and data consistency rely on H2 ACID guarantees. |

---

## Alternatives Considered

### Alternative 1: PostgreSQL (External Database Server)
- **Description:** Deploy PostgreSQL as a separate service. Application connects via JDBC.
- **Rejected because:** Adds operational complexity (separate service to deploy, manage, back up). Not justified for single-user, lightweight deployment model. Increases infrastructure requirements.

### Alternative 2: SQLite (Embedded Alternative)
- **Description:** Use SQLite as the embedded database (the previous choice in an earlier version).
- **Rejected because:** SQLite has more limited transaction support and SQL dialect than H2. H2 in PostgreSQL mode provides better compatibility with future PostgreSQL migration.

### Alternative 3: MongoDB or Document Store
- **Description:** Use a document-oriented database (MongoDB, RocksDB).
- **Rejected because:** Does not fit the lightweight, SQL-based data model used by the application. Additional learning curve and operational overhead.

### Alternative 4: File-Based / JSON Storage
- **Description:** Persist application state as JSON files in `APP_DATA_PATH`.
- **Rejected because:** No transaction guarantees, no query capability, poor performance on large datasets. Not suitable for complex relational data (conversations, messages, documents).

---

## References

- **Source:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #1: H2 as the persistence store
- **Source:** Q-1 (Technology rationale) — confirmed that H2 choice aligns with lightweight operation design driver
- **Source documents:**
  - `README.md` — mentions H2 database and prior SQLite migration
  - `application.yml` — H2 configuration with PostgreSQL mode
  - `src/main/java/net/stoerr/minichatgpt/service/DatabaseInitializationService.java` — H2 initialization

---

## Related ADRs

- *None yet* — ADR-001 covers Canvas conflict resolution.
- Future ADR candidates: persistence layer architecture, transaction boundaries.

---

## Follow-Up Actions

1. **Version management:** document the assumed H2 version (2.x) in deployment procedures and alert operators to the v1→v2 migration requirement for any legacy databases.
2. **Document backup strategy:** create `docs/deployment.md` or add to §07 explaining H2 backup procedure (file copy), recovery procedure, and version-specific import/export steps.
3. **Consider AUTO_SERVER mode:** if multi-process access is ever needed, evaluate H2's `AUTO_SERVER=TRUE` mode (trades embedded mode simplicity for network overhead in exchange for multi-process capability).
4. **If multi-user support is planned:** create an ADR to supersede this decision, evaluating PostgreSQL migration strategy.
5. **Schema migration:** ensure Flyway migrations remain PostgreSQL-compatible for future portability.
