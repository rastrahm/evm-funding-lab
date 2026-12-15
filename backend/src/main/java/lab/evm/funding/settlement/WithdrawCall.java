package lab.evm.funding.settlement;

import java.math.BigInteger;
import java.util.List;

import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.datatypes.Address;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.abi.datatypes.generated.Uint256;
import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;

final class WithdrawCall {

    static final String ALREADY_USED_SELECTOR = selector("AlreadyUsed(bytes32)");

    private WithdrawCall() {
    }

    static String encode(String to, BigInteger amount, byte[] idempotencyHash) {
        Function function = new Function(
                "withdraw",
                List.of(new Address(to), new Uint256(amount), new Bytes32(idempotencyHash)),
                List.of()
        );
        return FunctionEncoder.encode(function);
    }

    static String encodeUsed(byte[] idempotencyHash) {
        Function function = new Function(
                "used",
                List.of(new Bytes32(idempotencyHash)),
                List.of(new org.web3j.abi.TypeReference<org.web3j.abi.datatypes.Bool>() {})
        );
        return FunctionEncoder.encode(function);
    }

    static String encodeToken() {
        Function function = new Function(
                "token",
                List.of(),
                List.of(new org.web3j.abi.TypeReference<Address>() {})
        );
        return FunctionEncoder.encode(function);
    }

    private static String selector(String signature) {
        return Numeric.toHexString(Hash.sha3(signature.getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0, 10);
    }
}
