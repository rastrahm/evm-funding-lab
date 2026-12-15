// SPDX-License-Identifier: MIT
pragma solidity 0.8.24;

import {Test} from "forge-std/Test.sol";
import {LabToken} from "../src/LabToken.sol";
import {LabVault} from "../src/LabVault.sol";

contract LabVaultTest is Test {
    LabToken internal token;
    LabVault internal vault;
    address internal alice = makeAddr("alice");

    function setUp() public {
        token = new LabToken();
        vault = new LabVault(token);
        token.mint(address(vault), 100);
    }

    function testWithdrawPaysOnceAndMarksTheHash() public {
        bytes32 hash = keccak256("idem-key-1");

        vault.withdraw(alice, 40, hash);

        assertTrue(vault.used(hash));
        assertEq(token.balanceOf(alice), 40);
        assertEq(token.balanceOf(address(vault)), 60);
    }

    function testSecondWithdrawWithTheSameHashReverts() public {
        bytes32 hash = keccak256("same-key");
        vault.withdraw(alice, 40, hash);

        vm.expectRevert(abi.encodeWithSelector(LabVault.AlreadyUsed.selector, hash));
        vault.withdraw(alice, 40, hash);

        assertEq(token.balanceOf(alice), 40);
        assertEq(token.balanceOf(address(vault)), 60);
    }

    function testADifferentHashPaysAgain() public {
        vault.withdraw(alice, 10, keccak256("one"));
        vault.withdraw(alice, 15, keccak256("two"));

        assertEq(token.balanceOf(alice), 25);
    }

    function testAStrangerCannotWithdraw() public {
        vm.prank(alice);
        vm.expectRevert(LabVault.NotOwner.selector);
        vault.withdraw(alice, 1, keccak256("stranger"));

        assertEq(token.balanceOf(alice), 0);
        assertFalse(vault.used(keccak256("stranger")));
    }
}
