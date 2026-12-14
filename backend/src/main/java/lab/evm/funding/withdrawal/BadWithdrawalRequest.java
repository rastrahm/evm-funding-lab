package lab.evm.funding.withdrawal;

public class BadWithdrawalRequest extends RuntimeException {

    public BadWithdrawalRequest(String message) {
        super(message);
    }
}
