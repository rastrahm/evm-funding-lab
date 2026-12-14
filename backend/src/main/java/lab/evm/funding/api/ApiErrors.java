package lab.evm.funding.api;

import lab.evm.funding.withdrawal.BadWithdrawalRequest;
import lab.evm.funding.withdrawal.IdempotencyConflict;
import lab.evm.funding.withdrawal.WithdrawalNotFound;

import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiErrors {

    @ExceptionHandler(BadWithdrawalRequest.class)
    public ResponseEntity<ErrorBody> badRequest(BadWithdrawalRequest exception) {
        return ResponseEntity.badRequest().body(new ErrorBody(exception.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorBody> unreadable() {
        return ResponseEntity.badRequest().body(new ErrorBody("invalid body"));
    }

    @ExceptionHandler(IdempotencyConflict.class)
    public ResponseEntity<ErrorBody> conflict(IdempotencyConflict exception) {
        return ResponseEntity.unprocessableEntity().body(new ErrorBody(exception.getMessage()));
    }

    @ExceptionHandler(WithdrawalNotFound.class)
    public ResponseEntity<ErrorBody> missing(WithdrawalNotFound exception) {
        return ResponseEntity.status(404).body(new ErrorBody(exception.getMessage()));
    }
}
