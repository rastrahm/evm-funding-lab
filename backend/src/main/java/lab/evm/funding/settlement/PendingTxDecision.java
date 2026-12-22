package lab.evm.funding.settlement;

import java.math.BigInteger;

final class PendingTxDecision {

    enum Action {
        CONFIRM,
        REVERT_OR_RECOVER,
        RESEND,
        REPLACE
    }

    private PendingTxDecision() {
    }

    static Action decide(
            boolean receiptPresent,
            boolean receiptOk,
            boolean transactionKnown,
            BigInteger latestNonce,
            BigInteger storedNonce
    ) {
        if (receiptPresent && receiptOk) {
            return Action.CONFIRM;
        }
        if (receiptPresent) {
            return Action.REVERT_OR_RECOVER;
        }
        if (transactionKnown) {
            return Action.RESEND;
        }
        if (latestNonce.compareTo(storedNonce) > 0) {
            return Action.REPLACE;
        }
        return Action.RESEND;
    }
}
