package lab.evm.funding.withdrawal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class WithdrawalRequestTest {

    private static final String TOKEN = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String TO = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    @Test
    void canonicalAmountDropsLeadingZerosAndLowercasesAddresses() {
        WithdrawalRequest request = WithdrawalRequest.parse("00010", "0x" + "A".repeat(40), "0x" + "B".repeat(40));

        assertEquals("10", request.amount());
        assertEquals(TOKEN, request.token());
        assertEquals(TO, request.to());
    }

    @Test
    void zeroAmountIsRejected() {
        assertThrows(BadWithdrawalRequest.class, () -> WithdrawalRequest.parse("0", TOKEN, TO));
    }

    @Test
    void nonAddressIsRejected() {
        assertThrows(BadWithdrawalRequest.class, () -> WithdrawalRequest.parse("1", "not-an-address", TO));
    }
}
