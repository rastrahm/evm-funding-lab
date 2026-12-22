package lab.evm.funding.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;

class PendingTxDecisionTest {

    @Test
    void successfulReceiptConfirmsTheStoredHash() {
        assertEquals(
                PendingTxDecision.Action.CONFIRM,
                PendingTxDecision.decide(true, true, true, BigInteger.ONE, BigInteger.ZERO)
        );
    }

    @Test
    void revertedReceiptDoesNotSendAgainByItself() {
        assertEquals(
                PendingTxDecision.Action.REVERT_OR_RECOVER,
                PendingTxDecision.decide(true, false, true, BigInteger.ONE, BigInteger.ZERO)
        );
    }

    @Test
    void knownTransactionIsResent() {
        assertEquals(
                PendingTxDecision.Action.RESEND,
                PendingTxDecision.decide(false, false, true, BigInteger.ONE, BigInteger.ONE)
        );
    }

    @Test
    void droppedTransactionWithTheNonceStillFreeIsResent() {
        assertEquals(
                PendingTxDecision.Action.RESEND,
                PendingTxDecision.decide(false, false, false, BigInteger.valueOf(4), BigInteger.valueOf(4))
        );
    }

    @Test
    void consumedNonceWithoutAReceiptMayReplaceTheTransaction() {
        assertEquals(
                PendingTxDecision.Action.REPLACE,
                PendingTxDecision.decide(false, false, false, BigInteger.valueOf(5), BigInteger.valueOf(4))
        );
    }
}
