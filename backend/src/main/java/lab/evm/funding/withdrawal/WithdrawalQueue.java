package lab.evm.funding.withdrawal;

import java.util.UUID;

public interface WithdrawalQueue {

    void enqueue(UUID withdrawalId);
}
