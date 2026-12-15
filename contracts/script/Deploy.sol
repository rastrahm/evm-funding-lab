// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {Script, console} from "forge-std/Script.sol";
import {LabToken} from "../src/LabToken.sol";
import {LabVault} from "../src/LabVault.sol";

/// Deploys the lab token and the vault, then mints the supply into the vault.
/// Signer: SIGNER_PRIVATE_KEY. Mint: INITIAL_MINT, default 1_000_000 ether.
contract DeployScript is Script {
    function run() external {
        uint256 key = vm.envUint("SIGNER_PRIVATE_KEY");
        uint256 supply = vm.envOr("INITIAL_MINT", uint256(1_000_000 ether));

        vm.startBroadcast(key);
        LabToken token = new LabToken();
        LabVault vault = new LabVault(token);
        token.mint(address(vault), supply);
        vm.stopBroadcast();

        console.log("token", address(token));
        console.log("vault", address(vault));
        console.log("chain", block.chainid);
    }
}
