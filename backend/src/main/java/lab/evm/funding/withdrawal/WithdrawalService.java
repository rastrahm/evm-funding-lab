package lab.evm.funding.withdrawal;

import java.util.UUID;

import org.springframework.stereotype.Service;

@Service
public class WithdrawalService {

    private final WithdrawalStore store;
    private final WithdrawalQueue queue;
    private final IdempotencyEvaluator evaluator = new IdempotencyEvaluator();

    public WithdrawalService(WithdrawalStore store, WithdrawalQueue queue) {
        this.store = store;
        this.queue = queue;
    }

    public AcceptResult accept(String idempotencyKey, WithdrawalRequest request) {
        String hash = BodyFingerprint.of(request);
        return store.findByIdempotencyKey(idempotencyKey)
                .map(existing -> replayOrConflict(existing, hash))
                .orElseGet(() -> insertOrRecover(idempotencyKey, hash, request));
    }

    public Withdrawal find(UUID id) {
        return store.findById(id).orElseThrow(WithdrawalNotFound::new);
    }

    private AcceptResult insertOrRecover(String idempotencyKey, String hash, WithdrawalRequest request) {
        Withdrawal draft = Withdrawal.accepted(UUID.randomUUID(), idempotencyKey, hash, request);
        WithdrawalStore.InsertOutcome outcome = store.insertAccepted(draft);
        if (outcome instanceof WithdrawalStore.InsertOutcome.Duplicate) {
            Withdrawal winner = store.findByIdempotencyKey(idempotencyKey)
                    .orElseThrow(() -> new IllegalStateException("idempotency key disappeared after a unique conflict"));
            return replayOrConflict(winner, hash);
        }
        Withdrawal stored = ((WithdrawalStore.InsertOutcome.Stored) outcome).withdrawal();
        queue.enqueue(WithdrawalJob.first(stored.id()));
        return new AcceptResult.Created(stored);
    }

    private AcceptResult replayOrConflict(Withdrawal existing, String hash) {
        return switch (evaluator.evaluate(hash, existing.bodyHash())) {
            case REPLAY -> new AcceptResult.Replay(existing);
            case CONFLICT -> throw new IdempotencyConflict();
            case CREATED -> throw new IllegalStateException("an existing row is not a new key");
        };
    }
}
