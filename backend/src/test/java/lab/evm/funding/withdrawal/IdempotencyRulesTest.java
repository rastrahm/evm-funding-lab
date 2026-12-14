package lab.evm.funding.withdrawal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class IdempotencyRulesTest {

    private final IdempotencyEvaluator evaluator = new IdempotencyEvaluator();

    @Test
    void missingStoredHashIsCreated() {
        assertEquals(IdempotencyDecision.CREATED, evaluator.evaluate("abc", null));
    }

    @Test
    void sameHashIsReplay() {
        assertEquals(IdempotencyDecision.REPLAY, evaluator.evaluate("abc", "abc"));
    }

    @Test
    void differentHashIsConflict() {
        assertEquals(IdempotencyDecision.CONFLICT, evaluator.evaluate("abc", "def"));
    }

    @Test
    void blankKeyIsRejected() {
        assertThrows(BadWithdrawalRequest.class, () -> IdempotencyKeys.parse("  "));
    }
}
