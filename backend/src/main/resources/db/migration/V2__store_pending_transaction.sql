-- Signed bytes and hash are stored before broadcast so a retry can follow the same transaction.
alter table withdrawals
    add column pending_tx_hash text,
    add column signed_tx text,
    add column pending_nonce bigint;
