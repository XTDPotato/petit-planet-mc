package xbgd;

public final class ItemQualityTest {
    public static void main(String[] args) {
        check(0, ItemQuality.COMMON);
        check(1, ItemQuality.COMMON);
        check(2, ItemQuality.COMMON);
        check(3, ItemQuality.PURPLE);
        check(4, ItemQuality.GOLD);
        check(5, ItemQuality.GOLD);
    }

    private static void check(int grade, ItemQuality expected) {
        if (ItemQuality.fromGrade(grade) != expected) {
            throw new AssertionError("Grade " + grade + " should display as " + expected);
        }
    }
}
