package lab.evm.funding.withdrawal;

import java.math.BigInteger;
import java.util.regex.Pattern;

public record WithdrawalRequest(String amount, String token, String to) {

    private static final BigInteger UINT256_MAX = BigInteger.TWO.pow(256).subtract(BigInteger.ONE);
    private static final Pattern ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");

    public static WithdrawalRequest parse(String amount, String token, String to) {
        return new WithdrawalRequest(canonicalAmount(amount), address(token, "token"), address(to, "to"));
    }

    private static String canonicalAmount(String raw) {
        if (raw == null || raw.isEmpty() || !raw.chars().allMatch(Character::isDigit)) {
            throw new BadWithdrawalRequest("amount must be a positive integer string");
        }
        BigInteger value = new BigInteger(raw);
        if (value.signum() <= 0 || value.compareTo(UINT256_MAX) > 0) {
            throw new BadWithdrawalRequest("amount must be a positive integer string");
        }
        return value.toString();
    }

    private static String address(String raw, String field) {
        if (raw == null || !ADDRESS.matcher(raw).matches()) {
            throw new BadWithdrawalRequest(field + " must be an EVM address");
        }
        return raw.toLowerCase();
    }
}
