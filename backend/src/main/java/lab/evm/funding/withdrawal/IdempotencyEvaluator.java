package lab.evm.funding.withdrawal;

public final class IdempotencyEvaluator {

    public IdempotencyDecision evaluate(String incomingHash, String storedHash) {
        if (storedHash == null) {
            return IdempotencyDecision.CREATED;
        }
        if (incomingHash.equals(storedHash)) {
            return IdempotencyDecision.REPLAY;
        }
        return IdempotencyDecision.CONFLICT;
    }
}
