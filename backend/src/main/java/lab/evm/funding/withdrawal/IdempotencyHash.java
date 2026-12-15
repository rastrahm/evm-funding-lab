package lab.evm.funding.withdrawal;

import java.nio.charset.StandardCharsets;

import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;

public final class IdempotencyHash {

    private IdempotencyHash() {
    }

    public static byte[] ofKey(String idempotencyKey) {
        return Hash.sha3(idempotencyKey.getBytes(StandardCharsets.UTF_8));
    }

    public static String hex(String idempotencyKey) {
        return Numeric.toHexString(ofKey(idempotencyKey));
    }
}
