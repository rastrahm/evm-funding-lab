package lab.evm.funding.withdrawal;

public enum WithdrawalStatus {
    ACCEPTED("accepted"),
    PROCESSING("processing"),
    SETTLED("settled"),
    FAILED("failed");

    private final String wire;

    WithdrawalStatus(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public boolean isTerminal() {
        return this == SETTLED || this == FAILED;
    }

    public static WithdrawalStatus parse(String raw) {
        for (WithdrawalStatus status : values()) {
            if (status.wire.equals(raw)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown withdrawal status: " + raw);
    }
}
