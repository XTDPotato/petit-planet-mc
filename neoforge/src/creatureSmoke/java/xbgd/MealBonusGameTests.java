package xbgd;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class MealBonusGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void catalogMatchesDisplayedBonuses(GameTestHelper helper) throws java.io.IOException {
        try (var input = MealBonusGameTests.class.getResourceAsStream("/xbgd-food-details.json");
                var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            var details = JsonParser.parseReader(reader).getAsJsonObject();
            var kinds = new String[] {"\u9493\u9c7c\u4e4b\u529b", "\u5927\u529b\u64ad\u6d12", "\u5927\u529b\u6572\u4f10",
                    "\u5feb\u901f\u7ffb\u571f", "\u8f7b\u76c8\u6f5c\u884c", "\u5feb\u4e50\u4f20\u9012", "\u795e\u79d8\u7684\u5473\u9053"};
            var tiers = new String[] {"\u4e00\u9636", "\u4e8c\u9636", "\u4e09\u9636"};
            int count = 0;
            for (var meal : MealState.Meal.values()) {
                var detail = details.getAsJsonObject(meal.id);
                var bonus = MealBonus.of(meal.id);
                boolean hasEffect = detail != null && detail.has("effect");
                helper.assertTrue((bonus != null) == hasEffect, "Effect metadata mismatch: " + meal.id);
                if (!hasEffect) continue;
                count++;
                String text = detail.get("effect").getAsString();
                helper.assertTrue(text.startsWith(kinds[bonus.kind().ordinal()]), "Wrong effect for " + meal.id);
                if (bonus.kind() != MealBonus.Kind.DISCOMFORT)
                    helper.assertTrue(text.contains(tiers[bonus.tier() - 1]), "Wrong tier for " + meal.id);
                if (bonus.kind() != MealBonus.Kind.GIFT)
                    helper.assertTrue(text.contains(" " + bonus.amount()), "Wrong duration or charges for " + meal.id);
            }
            helper.assertTrue(count == 102, "A documented meal bonus was not verified");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void eatingFishRiceActivatesFishingForFortySeconds(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            var state = Xbgd.state(player);
            var meal = MealState.Meal.of(new ItemStack(
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id("dish_recipe_88"))));
            state.add(meal, 1);
            Xbgd.commit(player, state);
            Xbgd.confirmFullMeal(player, meal.ordinal());
            helper.assertTrue(Xbgd.state(player).strength() == 90 && Xbgd.state(player).count(meal).signum() == 0
                    && MealBonuses.tier(player, MealBonus.Kind.FISHING) == 2 && MealBonus.of(meal.id).amount() == 40,
                    "Fish rice must be consumed, restore 90 strength and grant tier II");
            var base = new FishingReel(FishingStruggle.Profile.LIGHT);
            var boosted = new FishingReel(FishingStruggle.Profile.LIGHT);
            for (int i = 0; i < 12; i++) {
                base.tick();
                boosted.tick(MealBonuses.seaReelMultiplier(MealBonuses.tier(player, MealBonus.Kind.FISHING)));
            }
            helper.assertTrue(boosted.progress() > base.progress() && boosted.tension() == base.tension()
                    && MealBonuses.riverBiteBoost(3, 2) == 2 && MealBonuses.riverBiteBoost(1, 2) == 0,
                    "Fishing bonus must help difficult fish without changing line tension");
        } finally {
            player.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void wateringStaysThreeByTwoWithSpreading(GameTestHelper helper) {
        var level = helper.getLevel();
        // GameTestHelper's mock overrides isCreative() even after switching game mode.
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "watering-test");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        CreatureGameTests.registerTestChannels(player);
        var center = helper.absolutePos(new BlockPos(3, 2, 3)).atY(245);
        try {
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(center.getX() + .5, center.getY() + 1, center.getZ() - 1.5);
            var state = Xbgd.state(player);
            state.restore(30);
            Xbgd.commit(player, state);
            var bonus = MealBonus.of("dish_recipe_1");
            MealBonuses.apply(player, bonus, false);
            for (var soil : BlockPos.withinManhattan(center, 2, 0, 2)) {
                level.setBlockAndUpdate(soil.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(soil, Blocks.FARMLAND.defaultBlockState());
            }
            var stack = new ItemStack(Items.WATER_BUCKET);
            player.getInventory().setItem(0, stack);
            var hit = new BlockHitResult(center.getCenter(), Direction.UP, center, false);
            player.setYRot(0);
            var targets = PrecisionPlanting.plots(player, hit, stack);
            helper.assertTrue(targets.size() == 6 && targets.stream().allMatch(PrecisionPlanting.Plot::valid),
                    "Six dry plots should be highlighted");
            PrecisionPlanting.finish(player, 0, false, stack, hit);
            for (int row = 0; row < 2; row++) for (int col = -1; col <= 1; col++) {
                var soil = center.offset(col, 0, row);
                helper.assertTrue(level.getBlockState(soil).getValue(FarmBlock.MOISTURE) == 7, "Wrong 3x2 footprint");
            }
            int wet = 0;
            for (var soil : BlockPos.withinManhattan(center, 2, 0, 2))
                if (level.getBlockState(soil).getValue(FarmBlock.MOISTURE) == 7) wet++;
            helper.assertTrue(wet == 6 && Xbgd.state(player).strength() == 24
                    && player.getInventory().getItem(0).is(Items.BUCKET), "Wrong water limit, strength or bucket");
            for (int i = 1; i < bonus.amount(); i++) MealBonuses.spend(player, MealBonus.Kind.SPREAD);
            helper.assertTrue(MealBonuses.tier(player, MealBonus.Kind.SPREAD) > 0, "Watering leaves fertilizer charges intact");
            player.getInventory().setItem(0, stack);
            PrecisionPlanting.finish(player, 0, false, stack, hit);
            helper.assertTrue(Xbgd.state(player).strength() == 24 && player.getInventory().getItem(0).is(Items.WATER_BUCKET),
                    "Repeated watering must not charge again");
        } finally {
            player.getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void tillingStealthDiscomfortAndGiftAreApplied(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            MealBonuses.apply(player, MealBonus.of("dish_recipe_117"), false);
            MealBonuses.apply(player, MealBonus.of("dish_recipe_95"), false);
            int tier = MealBonuses.tier(player, MealBonus.Kind.TILLING);
            helper.assertTrue(tier == 2 && MealBonuses.fasterWorkTicks(30, tier) < 30, "Tilling tier did not speed work");
            helper.assertTrue(MealBonuses.tier(player, MealBonus.Kind.STEALTH) == 1
                    && !ShoreCapture.startlesReefLife(player), "Stealth did not protect the approach");
            MealBonuses.apply(player, MealBonus.of("dish_standalone_37749"), false);
            var discomfort = player.getEffect(MobEffects.CONFUSION);
            helper.assertTrue(discomfort != null && discomfort.getDuration() == 3600, "Discomfort should last 180 seconds");
            var meal = MealState.Meal.of(new ItemStack(
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id("dish_recipe_54"))));
            MealBonuses.receiveGift(player, meal, MealBonus.of(meal.id));
            helper.assertTrue(Xbgd.state(player).strength() == 50 && !player.hasEffect(MobEffects.CONFUSION),
                    "Sharing Joy II should restore 50 strength and relieve discomfort");
        } finally {
            player.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }
}
