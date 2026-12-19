package xbgd;

public final class FishingReelTest {
    public static void main(String[] args) {
        verifyRequiredPull();
        for (int load = 0; load <= 100; load++) {
            int expected = load >= 70 ? 0xffff3038 : load >= 35 ? 0xffffdb32 : 0xffffffff;
            check(FishingReel.lineColor(load) == expected, "The cord uses three discrete colors");
            check(FishingReel.lineColor(load, 0) == FishingReel.WHITE_COLOR
                    && FishingReel.lineColor(load, 39) == FishingReel.WHITE_COLOR,
                    "The line stays white for the first two seconds even under load");
            check(FishingReel.lineColor(load, 40) == expected,
                    "At two seconds the original load colors take effect");
        }
        check(!FishingStruggle.enters(false, 1, 0) && !FishingStruggle.enters(false, 4, 0),
                "Freshwater fish always bypass the struggle");
        check(FishingStruggle.enters(true, 3, .75) && !FishingStruggle.enters(true, 3, .85)
                && FishingStruggle.enters(true, 4, .85) && !FishingStruggle.enters(true, 1, .2),
                "Rare sea fish usually struggle, with higher odds for gold fish");
        check(FishingReel.lineColor(FishingReel.lineLoad(30, .1)) == FishingReel.WHITE_COLOR
                && FishingReel.lineColor(FishingReel.lineLoad(30, 1)) == FishingReel.YELLOW_COLOR
                && FishingReel.lineColor(FishingReel.lineLoad(30, 1.7)) == FishingReel.RED_COLOR,
                "The actual line extension can change color without any change in input tension");
        check(redSurges(FishingStruggle.profile(3, .1)) == 1 && redSurges(FishingStruggle.profile(3, .9)) > 3,
                "Open water gives gentle fish one red run and stubborn fish more than three");
        verifyRareStruggle();
        var lively = FishingStruggle.Profile.LIVELY;
        var tap = new FishingReel(lively);
        check(tap.tension() == 0 && tap.progress() == 0, "Starts empty");
        tap.release();
        check(tap.tension() == 20, "One click adds 20% tension");
        tap.release();
        check(tap.tension() == 20, "Repeated releases cannot add tension");
        int warningTicks = 0;
        FishingReel.Result end = FishingReel.Result.ACTIVE;
        for (int tick = 0; tick < 90 && end == FishingReel.Result.ACTIVE; tick++) {
            end = tap.tick();
            if (tap.warning()) warningTicks++;
        }
        check(end == FishingReel.Result.SLACK && tap.tension() == -100, "Inactivity reaches -100%");
        check(warningTicks >= 19 && warningTicks <= 21, "Warning starts one second before escape");
        tap.press();
        check(!tap.warning(), "Holding hides the escape warning immediately");

        var hold = new FishingReel(lively);
        for (int tick = 0; hold.tension() < FishingReel.RED && tick < 70; tick++) {
            check(hold.tick() == FishingReel.Result.ACTIVE && !hold.warning(), "Hold builds positive tension");
        }
        check(hold.tension() >= FishingReel.RED, "Continuous hold reaches red");
        hold.release();
        for (int tick = 0; tick < 23; tick++) check(hold.tick() == FishingReel.Result.ACTIVE, "Release cools red");
        check(hold.tension() < FishingReel.YELLOW, "Released line is white again");
        hold.press();
        for (int tick = 0; tick < 75 && end != FishingReel.Result.OVERLOAD; tick++) end = hold.tick();
        check(end == FishingReel.Result.OVERLOAD && hold.tension() == 100, "Continuous pulling snaps at 100%");

        var run = new FishingReel(lively);
        for (int tick = 0; tick < 54; tick++) check(run.tick() == FishingReel.Result.ACTIVE, "Build red tension");
        run.release();
        int runProgress = run.progress();
        for (int tick = 1; tick <= 125; tick++) {
            check(run.tick() == FishingReel.Result.ACTIVE && run.progress() == runProgress,
                    "A red-line release gives the fish about six seconds to run without granting reel progress");
            check(run.releasedTicks() == tick, "Outward swim uses time since release, not hook age");
        }
        check(run.warning(), "Long escape still warns just before the snap");
        run.press();
        check(run.releasedTicks() == 0 && !run.warning(), "Re-press interrupts the escape");

        var feather = new FishingReel(lively);
        for (int tick = 0; tick < 46; tick++) check(feather.tick() == FishingReel.Result.ACTIVE, "Hold reaches red safely");
        feather.release();
        feather.press();
        feather.release();
        check(feather.tension() >= FishingReel.RED && feather.tension() < 100, "A brief click in red need not snap");
        end = FishingReel.Result.ACTIVE;
        for (int tick = 0; tick < 200 && end == FishingReel.Result.ACTIVE; tick++) {
            if (feather.tension() <= 65 && !feather.pulling()) feather.press();
            if (feather.tension() >= 86 && feather.pulling()) feather.release();
            end = feather.tick();
        }
        check(end == FishingReel.Result.CAUGHT && feather.progress() == 100, "Feathering succeeds before the line snaps");

        var initial=FishingStruggle.sample(lively,0,0,0,true);
        var burst=FishingStruggle.sample(lively,10,12,10,true);
        var counterPull=FishingStruggle.sample(lively,24,36,24,true);
        check(burst.distance()-initial.distance()>.9, "A hooked fish pulls the float away from the cast point");
        check(burst.distance()-counterPull.distance()>.9, "Player pulls the fish back between runs");
        check(burst.kick()-counterPull.kick()>.5, "Struggling tail and body peak during the run");
        double last = .8;
        for (int tick = 1; tick <= 125; tick++) {
            double distance = FishingStruggle.releasedDistance(lively,.8, tick);
            check(distance > last, "A released fish keeps swimming outward between bursts");
            last = distance;
        }
        check(FishingStruggle.releasedDistance(lively,.8,20) < 1.5
                && FishingStruggle.releasedDistance(lively,.8,40) > 1.9,
                "The escape covers the old one-second distance after two seconds");
        check(FishingStruggle.stepDistance(.8, 3, true) == FishingStruggle.MAX_STEP
                && FishingStruggle.stepDistance(3, .8, true) == -FishingStruggle.MAX_STEP,
                "Outward bursts and counterpull use the same bounded straight-line step");
        check(FishingStruggle.stepDistance(.8, 3, false) == FishingStruggle.MAX_STEP / 2,
                "Escape movement is capped at half the pulling speed");
        check(FishingStruggle.stepDistance(1, 1.125, true) == .125 && FishingStruggle.stepDistance(2, 2, true) == 0,
                "The fish reaches the target without overshooting it");
        double mouth=.46;
        check(FishingStruggle.APPROACH_TICKS == 40 && FishingStruggle.BITE_TICK == 140,
                "A lone fish approaches for two seconds and hooks on the third tap at seven seconds");
        for(int tick=60;tick<=140;tick+=40){
            check(Math.abs(FishingStruggle.tapDistance(tick,mouth)-mouth)<1e-6,
                    "The mouth, not the center, reaches the float");
            check(FishingStruggle.tapDistance(tick-20,mouth)>mouth+.4,"Fish backs up before each tap");
        }
        verifySchoolTaps();
        for (int tick = -10; tick <= 20; tick++) {
            check(FishSchoolScare.swim(tick) == 0 && FishSchoolScare.turn(tick) == 0
                    && FishSchoolScare.fade(tick) == 0, "The rest of the school waits one second after a bite");
        }
        check(FishSchoolScare.swim(21) > 0 && FishSchoolScare.swim(21) < .02,
                "Swimming away starts gently");
        check(FishSchoolScare.fade(25) == 0 && FishSchoolScare.fade(40) > 0
                && FishSchoolScare.fade(40) < 1, "Fish turn and swim before gradually fading");
        check(FishSchoolScare.swim(52) == 1 && FishSchoolScare.fade(52) == 1
                && FishSchoolScare.rejoin(52) == 0 && FishSchoolScare.rejoin(66) == 1,
                "A missed catch can return to the ordinary formation after scattering");
        verifyPresentation();
    }

    private static void verifyRequiredPull() {
        var light = FishingStruggle.select(false, 1, 0, 0);
        check(light == FishingStruggle.Profile.LIGHT && FishingStruggle.select(true, 4, .96, 0) == light,
                "Fish with no strong struggle still have a reel stage");
        var taps = new FishingReel(light);
        for (int i = 0; i < 13; i++) {
            taps.release();
            for (int tick = 0; tick < 12; tick++)
                check(taps.tick() == FishingReel.Result.ACTIVE, "Taps alone cannot land a fish");
            taps.press();
        }
        check(taps.progress() == 100, "This test must reach full progress by tapping");
        for (int tick = 1; tick < 12; tick++)
            check(taps.tick() == FishingReel.Result.ACTIVE, "Landing requires a sustained pull");
        check(taps.tick() == FishingReel.Result.CAUGHT, "A sustained pull can complete a full reel meter");

        var weak = new FishingReel(light);
        FishingReel.Result result = FishingReel.Result.ACTIVE;
        for (int tick = 0; tick < 30 && result == FishingReel.Result.ACTIVE; tick++) result = weak.tick();
        check(result == FishingReel.Result.CAUGHT, "An ordinary fish can be landed in one continuous pull");

        var strong = FishingStruggle.select(true, 4, 0, 0);
        check(strong == FishingStruggle.Profile.GOLD_GENTLE && strong.runs == 1,
                "Rare sea fish can get a one-run profile");
        var surge = FishingStruggle.sample(strong, FishingStruggle.surgeAge(44), 40, 30, true);
        check(FishingReel.lineColor(FishingReel.lineLoad(40, surge.distance()), 44) == FishingReel.RED_COLOR,
                "The first run remains visible after the two-second white-line interval");
    }

    private static void verifyRareStruggle() {
        int gold = CatchQuality.GOLD;
        check(!FishingStruggle.hasRareGlow(gold - 1) && FishingStruggle.hasRareGlow(gold)
                && FishingStruggle.hasRareGlow(CatchQuality.RADIANT), "Only gold and radiant silhouettes glow");
        check(FishingStruggle.enters(true, gold, .89) && !FishingStruggle.enters(true, gold, .90)
                && !FishingStruggle.enters(false, gold, 0), "Gold struggle is optional and limited to sea fish");
        for (double roll : new double[]{.1, .45, .9}) {
            var ordinary = FishingStruggle.profile(3, roll);
            var rare = FishingStruggle.profile(gold, roll);
            check(rare.reelSpeed < ordinary.reelSpeed && rare.reach > ordinary.reach && rare.runs == ordinary.runs,
                    "A rare profile is harder to reel in without losing variation in run count");
            for (double seed : new double[]{.13, .78}) {
                double left = 0, right = 0;
                for (int tick = 0; tick <= rare.runs * rare.period; tick++) {
                    double dart = FishingStruggle.dartOffset(rare, tick, seed);
                    check(Math.abs(dart) <= rare.dartWidth && FishingStruggle.dartOffset(ordinary, tick, seed) == 0,
                            "Rare darts are bounded and ordinary fish stay on the outward axis");
                    left = Math.min(left, dart);
                    right = Math.max(right, dart);
                }
                check(left < -.5 && right > .5, "The fish changes direction during a burst");
                check(FishingStruggle.dartOffset(rare, rare.runs * rare.period, seed) == 0,
                        "After the last burst the fish stops darting");
            }
            check(FishingStruggle.dartOffset(rare, 7, .13) > 0 && FishingStruggle.dartOffset(rare, 7, .78) < 0,
                    "The random seed changes which direction the first dart takes");
        }
        check(FishingStruggle.releasedOffset(-.8, 0) == -.8 && FishingStruggle.releasedOffset(-.8, 28) == 0
                && FishingStruggle.releasedOffset(-.8, 10) > -.8, "Letting go smoothly returns the fish to its outward lane");
    }

    private static void verifySchoolTaps() {
        int water = FishSchoolTiming.WATER_TICK;
        check(FishSchoolTiming.BITE_TICK - water == 184, "The school hooks 9.2 seconds after landing");
        int[] splashes = {58, 68, 71, 78, 89, 96, 99, 109, 114, 125, 129, 133, 145, 157, 165};
        for (int t = 0, i = 0; t < 184; t++) {
            boolean expected = i < splashes.length && t == splashes[i];
            check(FishSchoolTiming.splashAt(water + t) == expected, "Unexpected school ripple at tick " + t);
            if (expected) {
                int contacts = 0;
                for (int member = 0; member < 5; member++) {
                    double strength = FishSchoolTiming.contact(member, water + t);
                    if (strength == 1) contacts++;
                }
                int count = t == 78 || t == 133 || t == 157 || t == 165 ? 2 : 1;
                check(contacts == count, "The school motion and ripple must agree at tick " + t);
                i++;
            }
        }
        for (int member = 0; member < 5; member++) {
            check(FishSchoolTiming.contact(member, water + 174) == 0, "Quiet pause before the final bite");
            check(FishSchoolTiming.contact(member, FishSchoolTiming.BITE_TICK) == (member == 3 ? 1 : 0),
                    "Only one fish makes the final contact");
        }
    }

    private static int redSurges(FishingStruggle.Profile profile) {
        double position=FishingStruggle.startDistance();
        int episodes=0;
        boolean wasRed=false;
        for(int tick=0; tick<165; tick++){
            double target=FishingStruggle.sample(profile,tick,30,26,true).distance();
            position+=FishingStruggle.stepDistance(position,target,true);
            boolean red=FishingReel.lineColor(FishingReel.lineLoad(30,position-FishingStruggle.startDistance()))==FishingReel.RED_COLOR;
            if(red && !wasRed)episodes++;
            wasRed=red;
        }
        return episodes;
    }

    private static void verifyPresentation() {
        var ordinary = FishingCatch.Display.GRIP_DIALOG;
        var embrace = FishingCatch.Display.EMBRACE_DIALOG;
        check(FishingCatch.display(true, false, 1, 1500) == ordinary, "Each new ordinary species uses the grip dialogue");
        check(FishingCatch.display(false, false, 1, 1500) == FishingCatch.Display.REEL_ONLY,
                "A repeat ordinary catch goes straight into the backpack");
        check(FishingCatch.display(true, true, 1, 1500) == FishingCatch.Display.REEL_ONLY,
                "The inspection command disables new ordinary dialogue");
        check(FishingCatch.display(true, true, CatchQuality.GOLD, 1500) == embrace, "First gold fish must have dialogue");
        check(FishingCatch.display(false, false, CatchQuality.GOLD, 6000) == FishingCatch.Display.REEL_ONLY,
                "Repeat gold fish skip inspection even if large");
        check(FishingCatch.display(false, true, CatchQuality.RADIANT, 1500) == embrace,
                "Radiant fish must always have dialogue");
        check(CatchQuality.inspects(4, true, false) && !CatchQuality.inspects(4, false, true)
                && CatchQuality.inspects(5, false, false) && !CatchQuality.inspects(3, true, false)
                && CatchQuality.inspects(3, true, true), "Shared inspection policy");
        check(FishingCatch.display(false, true, 1, 6000) == embrace,
                "Large fish are embraced with dialogue even when ordinary first-catch inspection is disabled");
        check(FishingCatch.display(true, false, 4, 6000) == FishingCatch.Display.EMBRACE_DIALOG,
                "First large or gold catch also gets both dialogue pages");
        var pages = new FishingCatch.Pages(100, 12, 28);
        check(pages.visible(170) == 2 && !pages.ready(170), "The arrow stays hidden during typewriting");
        check(!pages.advance(170) && pages.ready(170) && pages.page() == 0, "First click only completes the page");
        check(!pages.advance(220) && !pages.ready(220) && pages.page() == 1, "Next click opens the second page");
        check(!pages.advance(250) && pages.ready(250), "Second page can also be accelerated");
        check(pages.advance(260), "Only a completed final page exits");
        var longPage = new FishingCatch.Pages(200, 180);
        check(longPage.visible(1000000) == 180 && longPage.advance(1000000),
                "A long rendered description never leaves the player locked after its final click");
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
