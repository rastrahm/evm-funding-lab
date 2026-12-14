package lab.evm.funding.withdrawal;

import java.util.Optional;
import java.util.UUID;

public interface WithdrawalStore {

    Optional<Withdrawal> findById(UUID id);

    Optional<Withdrawal> findByIdempotencyKey(String idempotencyKey);

    InsertOutcome insertAccepted(Withdrawal withdrawal);

    sealed interface InsertOutcome {
        record Stored(Withdrawal withdrawal) implements InsertOutcome {
        }

        record Duplicate() implements InsertOutcome {
        }
    }
}
