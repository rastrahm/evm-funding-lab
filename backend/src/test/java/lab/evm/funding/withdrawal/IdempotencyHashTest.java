package lab.evm.funding.withdrawal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class IdempotencyHashTest {

    @Test
    void keccakOfTheKeyMatchesCast() {
        assertEquals(
                "0x725f93d687ea9f7711becb4038efae6cf67dd0aac1f175edb3094663eb051c97",
                IdempotencyHash.hex("idem-key-1")
        );
    }
}
