package lab.evm.funding.withdrawal;

import java.util.UUID;

public record WithdrawalJob(UUID withdrawalId, int attempt) {

    public WithdrawalJob {
        if (attempt < 1) {
            throw new IllegalArgumentException("attempt must be at least 1");
        }
    }

    public static WithdrawalJob first(UUID withdrawalId) {
        return new WithdrawalJob(withdrawalId, 1);
    }

    public WithdrawalJob next() {
        return new WithdrawalJob(withdrawalId, attempt + 1);
    }

    public String encode() {
        return withdrawalId + ":" + attempt;
    }

    public static WithdrawalJob decode(String raw) {
        int split = raw.lastIndexOf(':');
        if (split <= 0 || split == raw.length() - 1) {
            throw new IllegalArgumentException("withdrawal job is missing an attempt");
        }
        UUID withdrawalId;
        try {
            withdrawalId = UUID.fromString(raw.substring(0, split));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("withdrawal job has a bad id");
        }
        int attempt;
        try {
            attempt = Integer.parseInt(raw.substring(split + 1));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("withdrawal job has a bad attempt");
        }
        return new WithdrawalJob(withdrawalId, attempt);
    }
}
