package lab.evm.funding.withdrawal;

public enum IdempotencyDecision {
    CREATED,
    REPLAY,
    CONFLICT
}
