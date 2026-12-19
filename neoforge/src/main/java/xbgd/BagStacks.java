package xbgd;

import java.math.BigInteger;

final class BagStacks {
    static final int LIMIT = 99;
    private static final BigInteger SIZE = BigInteger.valueOf(LIMIT);

    static int slots(BigInteger total) {
        if (total.signum() <= 0) return 0;
        return total.subtract(BigInteger.ONE).divide(SIZE).add(BigInteger.ONE)
                .min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
    }

    static int count(BigInteger total, int part) {
        if (part < 0) return 0;
        return total.subtract(BigInteger.valueOf((long) part * LIMIT))
                .max(BigInteger.ZERO).min(SIZE).intValue();
    }
}
