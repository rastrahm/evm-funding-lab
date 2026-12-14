package lab.evm.funding.withdrawal;

public interface SettlementPort {

    SettlementResult settle(Withdrawal withdrawal);
}
