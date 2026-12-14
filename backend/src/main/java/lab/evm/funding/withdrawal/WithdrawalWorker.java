package lab.evm.funding.withdrawal;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class WithdrawalWorker {

    private static final Logger log = LoggerFactory.getLogger(WithdrawalWorker.class);

    private final WithdrawalStore store;
    private final WithdrawalQueue queue;
    private final SettlementPort port;
    private final int maxAttempts;

    public WithdrawalWorker(
            WithdrawalStore store,
            WithdrawalQueue queue,
            SettlementPort port,
            @Value("${app.worker.max-attempts:3}") int maxAttempts
    ) {
        this.store = store;
        this.queue = queue;
        this.port = port;
        this.maxAttempts = maxAttempts;
    }

    public void handle(WithdrawalJob job) {
        Optional<Withdrawal> current = store.findById(job.withdrawalId());
        if (current.isEmpty()) {
            log.warn("withdrawal job has no row: {}", job.withdrawalId());
            return;
        }
        if (current.get().status().isTerminal()) {
            return;
        }
        Optional<Withdrawal> claimed = store.claimAttempt(job.withdrawalId(), job.attempt());
        if (claimed.isEmpty()) {
            return;
        }
        switch (port.settle(claimed.get())) {
            case SettlementResult.Confirmed confirmed -> settle(claimed.get(), job, confirmed.txHash());
            case SettlementResult.Definitive definitive -> fail(claimed.get().id(), job.attempt(), definitive.reason());
            case SettlementResult.Transient transientFailure -> retryOrFail(claimed.get(), job, transientFailure.reason());
        }
    }

    private void settle(Withdrawal withdrawal, WithdrawalJob job, String txHash) {
        if (store.markSettled(withdrawal.id(), job.attempt(), txHash)) {
            log.info("withdrawal settled {} {}", withdrawal.id(), txHash);
        }
    }

    private void retryOrFail(Withdrawal withdrawal, WithdrawalJob job, String reason) {
        if (job.attempt() >= maxAttempts) {
            fail(withdrawal.id(), job.attempt(), reason);
            return;
        }
        queue.enqueue(job.next());
        log.info("withdrawal retry scheduled {} attempt {}", withdrawal.id(), job.attempt());
    }

    private void fail(java.util.UUID id, int attempt, String reason) {
        if (store.markFailed(id, attempt)) {
            log.info("withdrawal failed {} attempt {} reason {}", id, attempt, reason);
        }
    }
}
