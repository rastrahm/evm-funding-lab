package lab.evm.funding.queue;

import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import lab.evm.funding.withdrawal.WithdrawalQueue;

import org.springframework.stereotype.Component;

@Component
public class InMemoryWithdrawalQueue implements WithdrawalQueue {

    private final Queue<UUID> ids = new ConcurrentLinkedQueue<>();

    @Override
    public void enqueue(UUID withdrawalId) {
        ids.add(withdrawalId);
    }

    public long count(UUID withdrawalId) {
        return ids.stream().filter(withdrawalId::equals).count();
    }
}
