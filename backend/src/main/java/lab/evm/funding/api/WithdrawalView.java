package lab.evm.funding.api;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

import lab.evm.funding.withdrawal.Withdrawal;

public record WithdrawalView(
        UUID id,
        String amount,
        String token,
        @JsonProperty("to") String to,
        String status,
        @JsonProperty("tx_hash") String txHash
) {

    public static WithdrawalView from(Withdrawal withdrawal) {
        return new WithdrawalView(
                withdrawal.id(),
                withdrawal.amount(),
                withdrawal.token(),
                withdrawal.to(),
                withdrawal.status().wire(),
                withdrawal.txHash()
        );
    }
}
