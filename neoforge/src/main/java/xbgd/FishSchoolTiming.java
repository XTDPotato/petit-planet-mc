package xbgd;

import java.util.List;

final class FishSchoolTiming {
    static final int CAST_FLIGHT_MS = 300;
    static final int WATER_TICK = CAST_FLIGHT_MS / 50;
    static final int GATHER_TICK = WATER_TICK + 26;
    static final int BITE_TICK = WATER_TICK + 184;
    static final int SURVIVOR = 3;

    // Offsets from splashdown. Paired approaches may reach the float a few ticks apart.
    record Tap(int waterTicks, int first, int second, int stagger) {
        int tick() { return WATER_TICK + waterTicks; }
    }

    static final List<Tap> TAPS = List.of(
            new Tap(58, 0, -1, 0), new Tap(68, 1, 2, 3), new Tap(78, 3, 4, 0),
            new Tap(89, 0, -1, 0), new Tap(96, 1, 2, 3), new Tap(109, 3, 4, 5),
            new Tap(125, 0, 2, 4), new Tap(133, 1, 4, 0), new Tap(145, 3, -1, 0),
            new Tap(157, 0, 2, 0), new Tap(165, 1, 4, 0));

    static boolean splashAt(long age) {
        for (Tap tap : TAPS)
            if (age == tap.tick() || (tap.second() >= 0 && age == tap.tick() + tap.stagger())) return true;
        return false;
    }

    static double gather(double age) {
        return Math.clamp((age - WATER_TICK) / (GATHER_TICK - WATER_TICK), 0, 1);
    }

    static double contact(int member, double age) {
        if (age >= BITE_TICK) return member == SURVIVOR ? 1 : 0;
        double contact = member == SURVIVOR ? pulse(age - BITE_TICK) : 0;
        for (Tap tap : TAPS) {
            if (member == tap.first()) contact = Math.max(contact, pulse(age - tap.tick()));
            if (member == tap.second()) contact = Math.max(contact, pulse(age - tap.tick() - tap.stagger()));
        }
        return contact;
    }

    private static double pulse(double offset) {
        double progress = Math.clamp(1 + (offset < 0 ? offset / 5 : -offset / 7), 0, 1);
        return progress * progress * (3 - 2 * progress);
    }
}
