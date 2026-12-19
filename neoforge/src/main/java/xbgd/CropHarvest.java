package xbgd;

final class CropHarvest {
    static final int SMALL = 0, NORMAL = 1, ODD = 2, BOUNTIFUL = 3, CROWN = 4;
    // Rows are minimum points followed by weights in thousandths.
    private static final int[][] ONE_DAY_QUALITY = {
            {0,1000,0,0,0}, {950,200,800,0,0}, {1000,0,920,40,40},
            {1020,0,840,120,40}, {1100,0,770,150,80}
    };
    private static final int[][] TWO_DAY_QUALITY = {
            {0,1000,0,0,0}, {1000,500,500,0,0}, {1100,380,600,20,0},
            {1950,200,800,0,0}, {2000,0,920,40,40}, {2020,0,880,80,40},
            {2040,0,840,120,40}, {2100,0,770,150,80}
    };
    private static final int[][] ONE_DAY_YIELD = {
            {0,1000,0,0}, {50,850,100,50}, {110,722,222,56}
    };
    private static final int[][] TWO_DAY_YIELD = {
            {0,1000,0,0}, {50,950,50,0}, {100,850,100,50}, {160,722,222,56}
    };

    static int count(int days, int points, int roll) {
        return choose(days == 1 ? ONE_DAY_YIELD : TWO_DAY_YIELD, points, roll) + 1;
    }

    static boolean multiple(int variant) {
        return variant == NORMAL || variant == ODD;
    }

    static int variant(int days, int points, int roll, boolean odd) {
        return switch (choose(days == 1 ? ONE_DAY_QUALITY : TWO_DAY_QUALITY, points, roll)) {
            case 0 -> SMALL;
            case 1 -> NORMAL;
            case 2 -> odd ? ODD : BOUNTIFUL;
            default -> CROWN;
        };
    }

    private static int choose(int[][] table, int points, int roll) {
        int row = table.length - 1;
        while (row > 0 && points < table[row][0]) row--;
        int[] weights = table[row];
        for (int i = 1; i < weights.length; i++) {
            roll -= weights[i];
            if (roll < 0) return i - 1;
        }
        throw new IllegalArgumentException("Harvest roll must be in [0, 1000)");
    }
}
