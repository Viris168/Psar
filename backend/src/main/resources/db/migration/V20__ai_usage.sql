-- Server-side accounting only. No prompts, tool payloads, credentials or provider messages.
create table ai_usage (
    id uuid primary key,
    created_at timestamptz not null default clock_timestamp(),
    user_id bigint not null,
    conversation_id uuid not null,
    model text not null,
    route text not null check (route in ('LOCAL','DEFAULT','FAST')),
    cohort text not null check (cohort in ('OFF','CONTROL','TREATMENT')),
    price_snapshot text,
    reserved_tokens bigint not null default 0 check (reserved_tokens >= 0),
    reserved_usd numeric(20,9) check (reserved_usd >= 0),
    input_tokens bigint check (input_tokens >= 0),
    cached_tokens bigint check (cached_tokens between 0 and input_tokens),
    output_tokens bigint check (output_tokens >= 0),
    estimated_usd numeric(20,9) check (estimated_usd >= 0),
    latency_ms bigint check (latency_ms >= 0),
    status text not null check (status in ('RESERVED','SUCCESS','FAILED','BLOCKED')),
    error_code text,
    settled boolean not null default false,
    check (not settled or (estimated_usd is not null and input_tokens is not null and output_tokens is not null))
);
create index ai_usage_daily on ai_usage(created_at);
create index ai_usage_conversation on ai_usage(user_id, conversation_id);
