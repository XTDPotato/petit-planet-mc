package xbgd;

/** Shared in-world calendar used by wildlife and seasonal foliage. */
enum WorldSeason {
    SPRING("spring"), SUMMER("summer"), AUTUMN("autumn"), WINTER("winter");

    private static final WorldSeason[] CYCLE = values();
    private static final long SEASON_TICKS = 28L * 24_000;
    final String id;

    WorldSeason(String id) { this.id = id; }

    static WorldSeason at(long dayTime) {
        return CYCLE[Math.floorMod(Math.floorDiv(dayTime, SEASON_TICKS), CYCLE.length)];
    }
}
