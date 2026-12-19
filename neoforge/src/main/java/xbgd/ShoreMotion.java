package xbgd;

enum ShoreMotion {
    CRAB(.85, 0), HERMIT(.58, 0), LOBSTER(.72, 0), SHRIMP(.72, 0), TIGER_PRAWN(.72, 0),
    MANTIS(.8, 10), URCHIN(.49, 0), STAR(.47, 0), ABALONE(.45, 0),
    BIVALVE(.45, 0), SCALLOP(0, 14), FIDDLER(.72, 24),
    SWIM_CRAB(.92, 26), HOP_SHRIMP(.7, 13), FEIGN_CRAB(.76, 45);

    final double pace;
    final int actionTicks;

    ShoreMotion(double pace, int actionTicks) {
        this.pace = pace;
        this.actionTicks = actionTicks;
    }

    static ShoreMotion forId(String id) {
        return switch (id) {
            case "shore_bean_shaped_fist_crab" -> FEIGN_CRAB;
            case "shore_fiddler_crab" -> FIDDLER;
            case "shore_moon_crab", "shore_flower_crab" -> SWIM_CRAB;
            case "shore_hingebeak_shrimp" -> HOP_SHRIMP;
            case "shore_tiger_prawn" -> TIGER_PRAWN;
            case "shore_purple_scallop" -> SCALLOP;
            case "shore_disk_abalone" -> ABALONE;
            default -> {
                if (id.contains("hermit_crab")) yield HERMIT;
                if (id.endsWith("_crab")) yield CRAB;
                if (id.endsWith("_lobster")) yield LOBSTER;
                if (id.endsWith("mantis_shrimp")) yield MANTIS;
                if (id.endsWith("_shrimp") || id.endsWith("_prawn")) yield SHRIMP;
                if (id.endsWith("_urchin")) yield URCHIN;
                if (id.endsWith("_star")) yield STAR;
                if (id.endsWith("_cockle") || id.endsWith("_oyster")) yield BIVALVE;
                throw new IllegalArgumentException("Missing coastal motion: " + id);
            }
        };
    }

    boolean sideWalk() {
        return this == CRAB || this == FIDDLER || this == SWIM_CRAB || this == FEIGN_CRAB;
    }

    boolean flees() {
        return sideWalk() || this == HERMIT || this == LOBSTER || this == SHRIMP
                || this == TIGER_PRAWN || this == MANTIS || this == HOP_SHRIMP;
    }

    boolean shellEscape() {
        return this == BIVALVE || this == SCALLOP || this == ABALONE;
    }
}
