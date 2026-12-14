package lab.evm.funding.withdrawal;

public class WithdrawalNotFound extends RuntimeException {

    public WithdrawalNotFound() {
        super("withdrawal not found");
    }
}
