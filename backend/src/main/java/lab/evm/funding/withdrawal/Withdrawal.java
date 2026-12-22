package lab.evm.funding.withdrawal;

import java.time.Instant;
import java.util.UUID;

public record Withdrawal(
        UUID id,
        String idempotencyKey,
        String bodyHash,
        String amount,
        String token,
        String to,
        WithdrawalStatus status,
        String txHash,
        int attempts,
        Instant createdAt,
        Instant updatedAt,
        String pendingTxHash,
        String signedTx,
        Long pendingNonce
) {

    public static Withdrawal accepted(UUID id, String idempotencyKey, String bodyHash, WithdrawalRequest request) {
        return new Withdrawal(
                id,
                idempotencyKey,
                bodyHash,
                request.amount(),
                request.token(),
                request.to(),
                WithdrawalStatus.ACCEPTED,
                null,
                0,
                null,
                null,
                null,
                null,
                null
        );
    }

    public boolean hasPendingTransaction() {
        return pendingTxHash != null && signedTx != null && pendingNonce != null;
    }
}
