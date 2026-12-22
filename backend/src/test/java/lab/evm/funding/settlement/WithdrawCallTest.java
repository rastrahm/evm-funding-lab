package lab.evm.funding.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigInteger;

import lab.evm.funding.withdrawal.IdempotencyHash;
import lab.evm.funding.withdrawal.SettlementPort;

import org.junit.jupiter.api.Test;

class WithdrawCallTest {

    @Test
    void withdrawCalldataMatchesCast() {
        byte[] hash = IdempotencyHash.ofKey("idem-key-1");
        String encoded = WithdrawCall.encode(
                "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                BigInteger.valueOf(1000),
                hash
        );

        assertEquals(
                "0x106e6290000000000000000000000000bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb00000000000000000000000000000000000000000000000000000000000003e8725f93d687ea9f7711becb4038efae6cf67dd0aac1f175edb3094663eb051c97",
                encoded
        );
        assertEquals("0x220f19f5", WithdrawCall.ALREADY_USED_SELECTOR);
    }

    @Test
    void blankChainSettingsKeepTheStub() throws Exception {
        SettlementPort port = new SettlementConfiguration().settlementPort("", 0L, "", "", null);

        assertInstanceOf(StubSettlement.class, port);
    }

    @Test
    void mainnetChainIdIsRefused() {
        SettlementConfiguration configuration = new SettlementConfiguration();

        assertThrows(IllegalStateException.class, () -> configuration.settlementPort(
                "http://127.0.0.1:8545",
                1L,
                "0x59c6995e998f97a5a0044966f0945389dc9e86dae88c7a8412f4603b6b78690d",
                "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                null
        ));
    }
}
