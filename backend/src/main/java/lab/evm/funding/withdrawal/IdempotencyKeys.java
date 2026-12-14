package lab.evm.funding.withdrawal;

public final class IdempotencyKeys {

    public static final int MAX_LENGTH = 255;

    private IdempotencyKeys() {
    }

    public static String parse(String raw) {
        if (raw == null) {
            throw required();
        }
        String key = raw.trim();
        if (key.isEmpty() || key.length() > MAX_LENGTH || containsWhitespace(key)) {
            throw required();
        }
        return key;
    }

    private static boolean containsWhitespace(String key) {
        return key.chars().anyMatch(Character::isWhitespace);
    }

    private static BadWithdrawalRequest required() {
        return new BadWithdrawalRequest("Idempotency-Key header is required");
    }
}
