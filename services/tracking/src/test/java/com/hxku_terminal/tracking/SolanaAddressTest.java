package com.hxku_terminal.tracking;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SolanaAddressTest {
    @Test
    void acceptsOnlyBase58AddressesThatDecodeTo32Bytes() {
        assertTrue(SolanaAddress.isValid("9AuDJoa2bDgcN2fisM9nBWdunvdNiyDiZo2dFCkArq2T"));
        assertTrue(SolanaAddress.isValid("1".repeat(32)));
        assertFalse(SolanaAddress.isValid("1".repeat(33)));
        assertFalse(SolanaAddress.isValid("z".repeat(44)));
        assertFalse(SolanaAddress.isValid("0".repeat(32)));
    }
}
