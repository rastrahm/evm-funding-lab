package lab.evm.funding.withdrawal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class WithdrawalJobTest {

    @Test
    void payloadRoundTrip() {
        WithdrawalJob job = WithdrawalJob.first(UUID.randomUUID());

        assertEquals(job, WithdrawalJob.decode(job.encode()));
    }

    @Test
    void attemptZeroIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new WithdrawalJob(UUID.randomUUID(), 0));
        assertThrows(IllegalArgumentException.class, () -> WithdrawalJob.decode(UUID.randomUUID() + ":0"));
    }
}
