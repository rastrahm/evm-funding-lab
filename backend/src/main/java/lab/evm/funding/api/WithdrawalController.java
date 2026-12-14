package lab.evm.funding.api;

import java.util.UUID;

import lab.evm.funding.withdrawal.AcceptResult;
import lab.evm.funding.withdrawal.BadWithdrawalRequest;
import lab.evm.funding.withdrawal.IdempotencyKeys;
import lab.evm.funding.withdrawal.WithdrawalRequest;
import lab.evm.funding.withdrawal.WithdrawalService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WithdrawalController {

    private final WithdrawalService withdrawals;

    public WithdrawalController(WithdrawalService withdrawals) {
        this.withdrawals = withdrawals;
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<WithdrawalView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody CreateWithdrawalBody body
    ) {
        String key = IdempotencyKeys.parse(idempotencyKey);
        WithdrawalRequest request = WithdrawalRequest.parse(body.amount(), body.token(), body.to());
        AcceptResult result = withdrawals.accept(key, request);
        WithdrawalView view = WithdrawalView.from(result.withdrawal());
        if (result instanceof AcceptResult.Created) {
            return ResponseEntity.status(201).body(view);
        }
        return ResponseEntity.ok(view);
    }

    @GetMapping("/withdrawals/{id}")
    public WithdrawalView get(@PathVariable String id) {
        return WithdrawalView.from(withdrawals.find(parseId(id)));
    }

    private static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException exception) {
            throw new BadWithdrawalRequest("invalid id");
        }
    }
}
