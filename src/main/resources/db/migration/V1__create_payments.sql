-- One payment per order (the checkout saga's payment step).
create table payments (
    order_id           uuid                     primary key,
    customer_id        uuid,
    amount             numeric(12, 2)           check (amount > 0),
    status             varchar(20)              not null,
    gateway_reference  varchar(100),
    decline_reason     varchar(40),
    version            bigint                   not null,
    created_at         timestamp with time zone not null,
    updated_at         timestamp with time zone not null,
    constraint ck_payments_status check (status in ('AUTHORIZED', 'DECLINED', 'VOIDED'))
);

create index ix_payments_customer on payments (customer_id, created_at);

-- Idempotent consumer: IDs of commands already handled.
create table processed_events (
    event_id      uuid                     primary key,
    event_type    varchar(200)             not null,
    processed_at  timestamp with time zone not null
);

create index ix_processed_events_processed_at on processed_events (processed_at);

-- Transactional outbox: replies saved with the change that caused them, then relayed to Kafka.
create table outbox_messages (
    id            uuid                     primary key,
    topic         varchar(200)             not null,
    message_key   varchar(200)             not null,
    event_type    varchar(200)             not null,
    payload       jsonb                    not null,
    created_at    timestamp with time zone not null,
    published_at  timestamp with time zone,
    attempts      integer                  not null default 0
);

create index ix_outbox_pending on outbox_messages (created_at, id) where published_at is null;
create index ix_outbox_published on outbox_messages (published_at) where published_at is not null;
