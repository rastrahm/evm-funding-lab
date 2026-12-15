package lab.evm.funding.settlement;

import java.io.IOException;
import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import lab.evm.funding.withdrawal.IdempotencyHash;
import lab.evm.funding.withdrawal.SettlementPort;
import lab.evm.funding.withdrawal.SettlementResult;
import lab.evm.funding.withdrawal.Withdrawal;

import org.web3j.abi.TypeReference;
import org.web3j.abi.datatypes.Address;
import org.web3j.abi.datatypes.Event;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.abi.datatypes.generated.Uint256;
import org.web3j.crypto.Credentials;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.methods.request.Transaction;
import org.web3j.protocol.core.methods.response.EthCall;
import org.web3j.protocol.core.methods.response.EthEstimateGas;
import org.web3j.protocol.core.methods.response.EthLog;
import org.web3j.protocol.core.methods.response.EthSendTransaction;
import org.web3j.protocol.core.methods.response.Log;
import org.web3j.protocol.core.methods.response.TransactionReceipt;
import org.web3j.protocol.exceptions.TransactionException;
import org.web3j.protocol.http.HttpService;
import org.web3j.tx.RawTransactionManager;
import org.web3j.tx.response.PollingTransactionReceiptProcessor;
import org.web3j.utils.Numeric;

public final class EvmSettlementAdapter implements SettlementPort, AutoCloseable {

    private static final Set<Long> MAINNET_CHAIN_IDS = Set.of(1L, 10L, 56L, 137L, 8453L, 42161L, 43114L);
    private static final Event SETTLED = new Event(
            "WithdrawalSettled",
            List.of(
                    new TypeReference<Bytes32>(true) {},
                    new TypeReference<Address>(true) {},
                    new TypeReference<Uint256>() {}
            )
    );

    private final Web3j web3;
    private final RawTransactionManager transactions;
    private final PollingTransactionReceiptProcessor receipts;
    private final String from;
    private final String vaultAddress;
    private volatile String vaultToken;

    public EvmSettlementAdapter(String rpcUrl, long chainId, String signerKey, String vaultAddress) throws IOException {
        if (MAINNET_CHAIN_IDS.contains(chainId)) {
            throw new IllegalStateException("chain id " + chainId + " is mainnet; this lab stays on a testnet");
        }
        this.web3 = Web3j.build(new HttpService(rpcUrl));
        Credentials credentials = Credentials.create(signerKey);
        this.from = credentials.getAddress();
        this.vaultAddress = vaultAddress;
        this.transactions = new RawTransactionManager(web3, credentials, chainId);
        this.receipts = new PollingTransactionReceiptProcessor(web3, Duration.ofSeconds(2).toMillis(), 15);
    }

    @Override
    public SettlementResult settle(Withdrawal withdrawal) {
        try {
            if (!token().equalsIgnoreCase(withdrawal.token())) {
                return new SettlementResult.Definitive("vault token does not match the withdrawal token");
            }
            byte[] hash = IdempotencyHash.ofKey(withdrawal.idempotencyKey());
            Optional<String> existing = settledTransaction(hash);
            if (existing.isPresent()) {
                return new SettlementResult.Confirmed(existing.get());
            }
            String data = WithdrawCall.encode(withdrawal.to(), new BigInteger(withdrawal.amount()), hash);
            Optional<String> estimateError = estimateError(data);
            if (estimateError.isPresent()) {
                return classify(estimateError.get(), hash);
            }
            EthSendTransaction sent = transactions.sendTransaction(gasPrice(), gasLimit(data), vaultAddress, data, BigInteger.ZERO);
            if (sent.hasError()) {
                return classify(sent.getError().getMessage(), hash);
            }
            TransactionReceipt receipt = receipts.waitForTransactionReceipt(sent.getTransactionHash());
            if (receipt.isStatusOK()) {
                return new SettlementResult.Confirmed(receipt.getTransactionHash());
            }
            Optional<String> recovered = settledTransaction(hash);
            if (recovered.isPresent()) {
                return new SettlementResult.Confirmed(recovered.get());
            }
            return new SettlementResult.Definitive("settlement reverted");
        } catch (IOException | TransactionException | RuntimeException exception) {
            return new SettlementResult.Transient(exception.getMessage() == null ? "rpc failure" : exception.getMessage());
        }
    }

    @Override
    public void close() {
        web3.shutdown();
    }

    private SettlementResult classify(String message, byte[] hash) throws IOException {
        if (message != null && message.toLowerCase().contains(WithdrawCall.ALREADY_USED_SELECTOR)) {
            Optional<String> recovered = settledTransaction(hash);
            if (recovered.isPresent()) {
                return new SettlementResult.Confirmed(recovered.get());
            }
            return new SettlementResult.Transient("idempotency hash is used but the settlement log is missing");
        }
        if (message == null || isTransient(message)) {
            return new SettlementResult.Transient(message == null ? "rpc failure" : message);
        }
        return new SettlementResult.Definitive(message);
    }

    private Optional<String> settledTransaction(byte[] hash) throws IOException {
        if (!used(hash)) {
            return Optional.empty();
        }
        EthLog logs = web3.ethGetLogs(new org.web3j.protocol.core.methods.request.EthFilter(
                DefaultBlockParameterName.EARLIEST,
                DefaultBlockParameterName.LATEST,
                vaultAddress
        ).addSingleTopic(org.web3j.abi.EventEncoder.encode(SETTLED)).addOptionalTopics(Numeric.toHexString(hash))).send();
        if (logs.hasError() || logs.getLogs() == null) {
            throw new IOException(logs.getError() == null ? "settlement log query failed" : logs.getError().getMessage());
        }
        for (EthLog.LogResult<?> result : logs.getLogs()) {
            if (result.get() instanceof Log log && log.getTransactionHash() != null) {
                return Optional.of(log.getTransactionHash());
            }
        }
        return Optional.empty();
    }

    private boolean used(byte[] hash) throws IOException {
        return Numeric.toBigInt(call(WithdrawCall.encodeUsed(hash))).signum() > 0;
    }

    private String token() throws IOException {
        String cached = vaultToken;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (vaultToken == null) {
                vaultToken = readAddress(WithdrawCall.encodeToken());
            }
            return vaultToken;
        }
    }

    private String readAddress(String data) throws IOException {
        String value = Numeric.cleanHexPrefix(call(data));
        if (value.length() < 40) {
            throw new IOException("token address is missing");
        }
        return "0x" + value.substring(value.length() - 40);
    }

    private String call(String data) throws IOException {
        EthCall response = web3.ethCall(
                Transaction.createEthCallTransaction(from, vaultAddress, data),
                DefaultBlockParameterName.LATEST
        ).send();
        if (response.isReverted() || response.hasError()) {
            throw new IOException(response.getError() == null ? response.getRevertReason() : response.getError().getMessage());
        }
        return response.getValue();
    }

    private Optional<String> estimateError(String data) throws IOException {
        EthEstimateGas estimate = web3.ethEstimateGas(
                Transaction.createEthCallTransaction(from, vaultAddress, data)
        ).send();
        if (estimate.hasError()) {
            return Optional.of(estimate.getError().getMessage());
        }
        return Optional.empty();
    }

    private BigInteger gasPrice() throws IOException {
        return web3.ethGasPrice().send().getGasPrice();
    }

    private BigInteger gasLimit(String data) throws IOException {
        EthEstimateGas estimate = web3.ethEstimateGas(
                Transaction.createEthCallTransaction(from, vaultAddress, data)
        ).send();
        return estimate.getAmountUsed().multiply(BigInteger.valueOf(6)).divide(BigInteger.valueOf(5));
    }

    private static boolean isTransient(String message) {
        String lower = message.toLowerCase();
        return lower.contains("timeout")
                || lower.contains("timed out")
                || lower.contains("connection")
                || lower.contains("nonce")
                || lower.contains("temporarily");
    }
}
