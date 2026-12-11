package com.hxku_terminal.tracking;

import java.math.BigInteger;

public final class SolanaAddress {
    private static final String BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

    private SolanaAddress() {}

    // Проверяем 32 байта публичного ключа, а не только длину строки Base58.
    public static boolean isValid(String value) {
        if (value == null || value.length() < 32 || value.length() > 44) {
            return false;
        }
        BigInteger number = BigInteger.ZERO;
        for (char c : value.toCharArray()) {
            int digit = BASE58.indexOf(c);
            if (digit < 0) return false;
            number = number.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(digit));
        }
        int leadingZeros = 0;
        while (leadingZeros < value.length() && value.charAt(leadingZeros) == '1') leadingZeros++;
        return leadingZeros + (number.bitLength() + 7) / 8 == 32;
    }
}
