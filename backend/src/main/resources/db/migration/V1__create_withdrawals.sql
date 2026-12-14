-- to_address stores the API field "to".
create table withdrawals (
    id uuid primary key default gen_random_uuid(),
    idempotency_key text not null,
    body_hash text not null,
    amount text not null,
    token text not null,
    to_address text not null,
    status text not null,
    tx_hash text,
    attempts integer not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint withdrawals_idempotency_key_key unique (idempotency_key),
    constraint withdrawals_status_check check (status in ('accepted', 'processing', 'settled', 'failed')),
    constraint withdrawals_attempts_check check (attempts >= 0)
);

create or replace function set_withdrawals_updated_at()
returns trigger
language plpgsql
as $$
begin
    new.updated_at = now();
    return new;
end;
$$;

create trigger withdrawals_set_updated_at
before update on withdrawals
for each row
execute function set_withdrawals_updated_at();
