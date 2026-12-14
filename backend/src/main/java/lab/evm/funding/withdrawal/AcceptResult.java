package lab.evm.funding.withdrawal;

public sealed interface AcceptResult {

    Withdrawal withdrawal();

    record Created(Withdrawal withdrawal) implements AcceptResult {
    }

    record Replay(Withdrawal withdrawal) implements AcceptResult {
    }
}
