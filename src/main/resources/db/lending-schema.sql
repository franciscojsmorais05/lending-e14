-- Lending System schema (PostgreSQL). Statements are separated by semicolons only.

-- catalog module: owns the item and its state
create table if not exists item (
    code             varchar(20)  primary key,
    model            varchar(100) not null,
    needs_inspection boolean      not null default false
);

-- issues module: written staff approval to issue one item to one student despite an overdue item
create table if not exists staff_approval (
    id          bigserial    primary key,
    student_id  varchar(40)  not null,
    item_code   varchar(20)  not null references item (code),
    approved_by varchar(40)  not null,
    approved_at timestamptz  not null,
    expires_at  timestamptz  not null,
    revoked_at  timestamptz
);

-- issues module: one row per handover, closed by returned_at
create table if not exists issue (
    id          bigserial    primary key,
    item_code   varchar(20)  not null references item (code),
    staff_id    varchar(40)  not null,
    student_id  varchar(40)  not null,
    issued_at   timestamptz  not null default now(),
    due_at      timestamptz  not null,
    returned_at timestamptz,
    approval_id bigint references staff_approval (id)
);

-- active issues of a student, used for the overdue check
create index if not exists active_issues_by_student
    on issue (student_id) where returned_at is null;

-- INVARIANT: at most one active (not returned) issue per item.
-- Partial index: returned issues stay as history and do not block a new issue.
create unique index if not exists one_active_issue_per_item
    on issue (item_code) where returned_at is null;

-- issues module: one row per client intent (idempotency key), written in the same
-- transaction as the issue, so the effect and its replayable result commit together
create table if not exists idempotency_record (
    idem_key            varchar(100) primary key,
    request_fingerprint char(64)     not null,
    outcome             varchar(10),
    issue_id            bigint references issue (id),
    item_code           varchar(20),
    refusal_reason      varchar(30),
    created_at          timestamptz  not null default now()
);
