// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {LabToken} from "./LabToken.sol";

/// Dispenser for one lab ERC-20.
/// `idempotencyHash` is keccak256 of the UTF-8 Idempotency-Key. The contract does not hash it again.
contract LabVault {
    address public immutable owner;
    LabToken public immutable token;
    mapping(bytes32 => bool) public used;

    event WithdrawalSettled(bytes32 indexed idempotencyHash, address indexed to, uint256 amount);

    error AlreadyUsed(bytes32 idempotencyHash);
    error NotOwner();
    error TransferFailed();
    error ZeroAddress();
    error ZeroAmount();

    constructor(LabToken token_) {
        if (address(token_) == address(0)) revert ZeroAddress();
        owner = msg.sender;
        token = token_;
    }

    function withdraw(address to, uint256 amount, bytes32 idempotencyHash) external {
        if (msg.sender != owner) revert NotOwner();
        if (to == address(0)) revert ZeroAddress();
        if (amount == 0) revert ZeroAmount();
        if (used[idempotencyHash]) revert AlreadyUsed(idempotencyHash);

        used[idempotencyHash] = true;
        if (!token.transfer(to, amount)) revert TransferFailed();
        emit WithdrawalSettled(idempotencyHash, to, amount);
    }
}
