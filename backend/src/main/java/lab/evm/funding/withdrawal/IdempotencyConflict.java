package lab.evm.funding.withdrawal;

public class IdempotencyConflict extends RuntimeException {

    public IdempotencyConflict() {
        super("idempotency key already used with a different body");
    }
}
