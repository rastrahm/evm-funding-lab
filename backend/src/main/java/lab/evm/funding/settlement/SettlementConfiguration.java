package lab.evm.funding.settlement;

import java.io.IOException;
import java.util.Set;

import lab.evm.funding.withdrawal.SettlementPort;
import lab.evm.funding.withdrawal.WithdrawalStore;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SettlementConfiguration {

    private static final Set<Long> MAINNET_CHAIN_IDS = Set.of(1L, 10L, 56L, 137L, 8453L, 42161L, 43114L);

    @Bean
    SettlementPort settlementPort(
            @Value("${app.chain.rpc-url:}") String rpcUrl,
            @Value("${app.chain.chain-id:0}") long chainId,
            @Value("${app.chain.signer-key:}") String signerKey,
            @Value("${app.chain.vault-address:}") String vaultAddress,
            WithdrawalStore store
    ) throws IOException {
        if (rpcUrl.isBlank() || chainId == 0 || signerKey.isBlank() || vaultAddress.isBlank()) {
            return StubSettlement.confirm();
        }
        if (MAINNET_CHAIN_IDS.contains(chainId)) {
            throw new IllegalStateException("chain id " + chainId + " is mainnet; this lab stays on a testnet");
        }
        return new EvmSettlementAdapter(rpcUrl, chainId, signerKey, vaultAddress, store);
    }
}
