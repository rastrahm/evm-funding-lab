package lab.evm.funding.settlement;

import java.util.concurrent.atomic.AtomicInteger;

import lab.evm.funding.withdrawal.SettlementPort;
import lab.evm.funding.withdrawal.SettlementResult;
import lab.evm.funding.withdrawal.Withdrawal;

import org.springframework.stereotype.Component;

@Component
public final class StubSettlement implements SettlementPort {

    public enum Mode {
        CONFIRM,
        TRANSIENT,
        DEFINITIVE
    }

    private final Mode mode;
    private final AtomicInteger calls = new AtomicInteger();

    public StubSettlement() {
        this(Mode.CONFIRM);
    }

    private StubSettlement(Mode mode) {
        this.mode = mode;
    }

    public static StubSettlement confirm() {
        return new StubSettlement(Mode.CONFIRM);
    }

    public static StubSettlement transientFailure() {
        return new StubSettlement(Mode.TRANSIENT);
    }

    public static StubSettlement definitiveFailure() {
        return new StubSettlement(Mode.DEFINITIVE);
    }

    public int calls() {
        return calls.get();
    }

    @Override
    public SettlementResult settle(Withdrawal withdrawal) {
        calls.incrementAndGet();
        return switch (mode) {
            case CONFIRM -> new SettlementResult.Confirmed("stub:" + withdrawal.id());
            case TRANSIENT -> new SettlementResult.Transient("stub transient failure");
            case DEFINITIVE -> new SettlementResult.Definitive("stub definitive failure");
        };
    }
}
