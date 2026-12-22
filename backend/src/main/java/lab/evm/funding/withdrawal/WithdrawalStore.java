package lab.evm.funding.withdrawal;

import java.util.Optional;
import java.util.UUID;

public interface WithdrawalStore {

    Optional<Withdrawal> findById(UUID id);

    Optional<Withdrawal> findByIdempotencyKey(String idempotencyKey);

    InsertOutcome insertAccepted(Withdrawal withdrawal);

    Optional<Withdrawal> claimAttempt(UUID id, int attempt);

    boolean markSettled(UUID id, int attempt, String txHash);

    boolean markFailed(UUID id, int attempt);

    boolean savePendingTransaction(UUID id, int attempt, String pendingTxHash, String signedTx, long nonce);

    sealed interface InsertOutcome {
        record Stored(Withdrawal withdrawal) implements InsertOutcome {
        }

        record Duplicate() implements InsertOutcome {
        }
    }
}
