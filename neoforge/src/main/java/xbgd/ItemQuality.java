package xbgd;

enum ItemQuality {
    COMMON(0xFFF4F4F0, 0x635841, 0),
    PURPLE(0xFFB47BC5, 0x865692, 3),
    GOLD(0xFFD6A953, 0x936319, 4);

    final int background;
    final int text;
    final int grade;

    ItemQuality(int background, int text, int grade) {
        this.background = background;
        this.text = text;
        this.grade = grade;
    }

    static ItemQuality fromGrade(int grade) {
        return switch (grade) {
            case 3 -> PURPLE;
            case 4, 5 -> GOLD;
            default -> COMMON;
        };
    }
}
