package lab.evm.funding.withdrawal;

import java.util.Optional;
import java.util.UUID;

public interface WithdrawalQueue {

    void enqueue(WithdrawalJob job);

    Optional<WithdrawalJob> poll();

    Optional<WithdrawalJob> take(java.time.Duration timeout);

    long count(UUID withdrawalId);
}
