package lab.evm.funding.api;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CreateWithdrawalBody(
        String amount,
        String token,
        @JsonProperty("to") String to
) {
}
