package io.github.egeozdemirr.corebank.e2e.support;

import java.util.concurrent.ThreadLocalRandom;

/** Random T.C. Kimlik No values that pass the check digit algorithm; synthetic, never a real person's. */
public final class SyntheticTckn {

    private static final int BASE_DIGITS = 9;
    private static final int ODD_WEIGHT = 7;
    private static final int RADIX = 10;

    private SyntheticTckn() {
    }

    public static String next() {
        int[] digits = new int[BASE_DIGITS + 2];
        digits[0] = 1 + ThreadLocalRandom.current().nextInt(RADIX - 1);
        for (int index = 1; index < BASE_DIGITS; index++) {
            digits[index] = ThreadLocalRandom.current().nextInt(RADIX);
        }
        int oddPositions = digits[0] + digits[2] + digits[4] + digits[6] + digits[8];
        int evenPositions = digits[1] + digits[3] + digits[5] + digits[7];
        digits[BASE_DIGITS] = Math.floorMod(oddPositions * ODD_WEIGHT - evenPositions, RADIX);
        int sum = 0;
        for (int index = 0; index < BASE_DIGITS + 1; index++) {
            sum += digits[index];
        }
        digits[BASE_DIGITS + 1] = sum % RADIX;
        StringBuilder tckn = new StringBuilder();
        for (int digit : digits) {
            tckn.append(digit);
        }
        return tckn.toString();
    }
}
