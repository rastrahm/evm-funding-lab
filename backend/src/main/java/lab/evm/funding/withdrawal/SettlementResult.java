package lab.evm.funding.withdrawal;

public sealed interface SettlementResult {

    record Confirmed(String txHash) implements SettlementResult {
    }

    record Transient(String reason) implements SettlementResult {
    }

    record Definitive(String reason) implements SettlementResult {
    }
}
