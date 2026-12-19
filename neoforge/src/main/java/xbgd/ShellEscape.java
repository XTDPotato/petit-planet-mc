package xbgd;

final class ShellEscape {
    static final int STARTLE_TICKS = 7;
    static final int HOP_TICKS = 12;
    static final int BOLT_TICKS = STARTLE_TICKS + 6 * HOP_TICKS - 1;
    static final int FADE_TICKS = 96;
    static final int END_TICKS = 120;

    private ShellEscape() {}
}
