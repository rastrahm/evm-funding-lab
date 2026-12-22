package lab.evm.funding.persistence;

import java.util.Optional;
import java.util.UUID;

import lab.evm.funding.withdrawal.Withdrawal;
import lab.evm.funding.withdrawal.WithdrawalStatus;
import lab.evm.funding.withdrawal.WithdrawalStore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PgWithdrawalStore implements WithdrawalStore {

    private static final String COLUMNS = """
            id, idempotency_key, body_hash, amount, token, to_address, status, tx_hash, attempts,
            created_at, updated_at, pending_tx_hash, signed_tx, pending_nonce
            """;

    private static final RowMapper<Withdrawal> ROWS = (rs, rowNumber) -> new Withdrawal(
            rs.getObject("id", UUID.class),
            rs.getString("idempotency_key"),
            rs.getString("body_hash"),
            rs.getString("amount"),
            rs.getString("token"),
            rs.getString("to_address"),
            WithdrawalStatus.parse(rs.getString("status")),
            rs.getString("tx_hash"),
            rs.getInt("attempts"),
            rs.getObject("created_at", java.time.OffsetDateTime.class).toInstant(),
            rs.getObject("updated_at", java.time.OffsetDateTime.class).toInstant(),
            rs.getString("pending_tx_hash"),
            rs.getString("signed_tx"),
            rs.getObject("pending_nonce", Long.class)
    );

    private final NamedParameterJdbcTemplate jdbc;

    public PgWithdrawalStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Withdrawal> findById(UUID id) {
        return one("select " + COLUMNS + " from withdrawals where id = :id",
                new MapSqlParameterSource("id", id));
    }

    @Override
    public Optional<Withdrawal> findByIdempotencyKey(String idempotencyKey) {
        return one("select " + COLUMNS + " from withdrawals where idempotency_key = :idempotencyKey",
                new MapSqlParameterSource("idempotencyKey", idempotencyKey));
    }

    @Override
    @Transactional
    public InsertOutcome insertAccepted(Withdrawal withdrawal) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", withdrawal.id())
                .addValue("idempotencyKey", withdrawal.idempotencyKey())
                .addValue("bodyHash", withdrawal.bodyHash())
                .addValue("amount", withdrawal.amount())
                .addValue("token", withdrawal.token())
                .addValue("toAddress", withdrawal.to())
                .addValue("status", withdrawal.status().wire());
        try {
            Withdrawal stored = jdbc.queryForObject("""
                    insert into withdrawals (
                        id, idempotency_key, body_hash, amount, token, to_address, status
                    ) values (
                        :id, :idempotencyKey, :bodyHash, :amount, :token, :toAddress, :status
                    )
                    returning
                    """ + COLUMNS, params, ROWS);
            return new InsertOutcome.Stored(stored);
        } catch (DuplicateKeyException exception) {
            return new InsertOutcome.Duplicate();
        }
    }

    @Override
    @Transactional
    public Optional<Withdrawal> claimAttempt(UUID id, int attempt) {
        if (attempt < 1) {
            throw new IllegalArgumentException("attempt must be at least 1");
        }
        if (attempt == 1) {
            return one("""
                    update withdrawals
                    set status = 'processing', attempts = 1
                    where id = :id and status = 'accepted' and attempts = 0
                    returning
                    """ + COLUMNS, new MapSqlParameterSource("id", id));
        }
        return one("""
                update withdrawals
                set attempts = :attempt
                where id = :id and status = 'processing' and attempts = :previous
                returning
                """ + COLUMNS, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("attempt", attempt)
                .addValue("previous", attempt - 1));
    }

    @Override
    @Transactional
    public boolean markSettled(UUID id, int attempt, String txHash) {
        int updated = jdbc.update("""
                update withdrawals
                set status = 'settled', tx_hash = :txHash,
                    pending_tx_hash = null, signed_tx = null, pending_nonce = null
                where id = :id and status = 'processing' and attempts = :attempt
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("attempt", attempt)
                .addValue("txHash", txHash));
        return updated == 1;
    }

    @Override
    @Transactional
    public boolean markFailed(UUID id, int attempt) {
        int updated = jdbc.update("""
                update withdrawals
                set status = 'failed',
                    pending_tx_hash = null, signed_tx = null, pending_nonce = null
                where id = :id and status = 'processing' and attempts = :attempt
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("attempt", attempt));
        return updated == 1;
    }

    @Override
    @Transactional
    public boolean savePendingTransaction(UUID id, int attempt, String pendingTxHash, String signedTx, long nonce) {
        int updated = jdbc.update("""
                update withdrawals
                set pending_tx_hash = :pendingTxHash, signed_tx = :signedTx, pending_nonce = :nonce
                where id = :id and status = 'processing' and attempts = :attempt
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("attempt", attempt)
                .addValue("pendingTxHash", pendingTxHash)
                .addValue("signedTx", signedTx)
                .addValue("nonce", nonce));
        return updated == 1;
    }

    private Optional<Withdrawal> one(String sql, MapSqlParameterSource params) {
        return jdbc.query(sql, params, ROWS).stream().findFirst();
    }
}
