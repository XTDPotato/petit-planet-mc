package xbgd;

import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

final class MealBonuses {
    private static final String STORAGE = "xbgd_meal_bonuses";

    static void eat(ServerPlayer player, MealState.Meal meal) {
        apply(player, MealBonus.of(meal.id), false);
    }

    static void eat(ServerPlayer player, ItemStack stack) {
        var meal = MealState.Meal.of(stack);
        if (meal != null) eat(player, meal);
    }

    static void apply(ServerPlayer player, MealBonus bonus, boolean shared) {
        if (bonus == null || bonus.kind() == MealBonus.Kind.GIFT) return;
        int amount = shared ? Math.max(1, bonus.amount() / 2) : bonus.amount();
        String key = key(bonus.kind());
        var saved = player.getPersistentData().getCompound(STORAGE);
        var entry = new CompoundTag();
        int currentTier = tier(player, bonus.kind());
        if (currentTier > bonus.tier()) return;
        switch (bonus.kind()) {
            case DISCOMFORT -> player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, amount * 20, 0, false, false));
            case SPREAD, BREAK -> {
                entry.putInt("charges", currentTier == bonus.tier()
                        ? Math.max(saved.getCompound(key).getInt("charges"), amount) : amount);
                entry.putInt("tier", bonus.tier());
            }
            case FISHING, TILLING, STEALTH -> {
                long end = player.getServer().overworld().getGameTime() + amount * 20L;
                if (currentTier == bonus.tier()) end = Math.max(end, saved.getCompound(key).getLong("until"));
                entry.putLong("until", end);
                entry.putInt("tier", bonus.tier());
            }
            default -> throw new IllegalStateException("Unsupported eaten bonus: " + bonus.kind());
        }
        if (!entry.isEmpty()) {
            saved.put(key, entry);
            player.getPersistentData().put(STORAGE, saved);
        }
        player.displayClientMessage(Component.translatable("effect.xbgd.meal." + key), true);
    }

    static int tier(Player player, MealBonus.Kind kind) {
        if (!(player instanceof ServerPlayer server)) return 0;
        var entry = server.getPersistentData().getCompound(STORAGE).getCompound(key(kind));
        if (entry.getInt("charges") <= 0 && entry.getLong("until") <= server.getServer().overworld().getGameTime()) return 0;
        return entry.getInt("tier");
    }

    static void spend(ServerPlayer player, MealBonus.Kind kind) {
        String key = key(kind);
        var saved = player.getPersistentData().getCompound(STORAGE);
        var entry = saved.getCompound(key);
        int count = entry.getInt("charges");
        if (count == 1) saved.remove(key);
        else if (count > 1) entry.putInt("charges", count - 1);
    }

    static int riverBiteBoost(int quality, int tier) {
        return quality < 3 ? 0 : tier;
    }

    static double seaReelMultiplier(int tier) {
        return 1 + tier * .20;
    }

    static int fasterWorkTicks(int ticks, int tier) {
        return Math.max(1, (ticks * 5 + 4 + tier) / (5 + tier));
    }

    static void gift(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer giver) || !giver.isShiftKeyDown()
                || !(event.getTarget() instanceof ServerPlayer receiver) || giver == receiver
                || receiver.isSpectator() || !receiver.isAlive() || !BackpackTools.canSwitch(giver)) return;
        int shown = Showcase.heldSlot(giver);
        boolean fromBackpack = Showcase.held(giver, shown);
        var source = Xbgd.state(giver);
        var held = event.getItemStack();
        var meal = fromBackpack ? MealState.Meal.fromSlot(shown) : MealState.Meal.of(held);
        if (meal == null || meal.strength <= 0) return;
        var bonus = MealBonus.of(meal.id);
        if (bonus == null || bonus.kind() == MealBonus.Kind.DISCOMFORT) return;
        if (fromBackpack) {
            if (source.count(meal).signum() <= 0) return;
            source.subtract(meal, 1);
            Xbgd.commit(giver, source);
            Showcase.updateCount(giver, shown, source.count(meal)
                    .min(java.math.BigInteger.valueOf(Long.MAX_VALUE)).longValue());
        } else {
            held.shrink(1);
        }
        receiveGift(receiver, meal, bonus);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    static void receiveGift(ServerPlayer player, MealState.Meal meal, MealBonus bonus) {
        var state = Xbgd.state(player);
        boolean sharingFood = bonus.kind() == MealBonus.Kind.GIFT;
        int restored = sharingFood ? bonus.amount() : meal.strength / 2;
        state.setCapacity(Math.max(state.capacity(), restored), false);
        state.changeStrength(restored);
        Xbgd.commit(player, state);
        if (sharingFood) {
            player.removeEffect(MobEffects.CONFUSION);
            player.displayClientMessage(Component.translatable("effect.xbgd.meal.gift"), true);
        } else {
            apply(player, bonus, true);
        }
    }

    private static String key(MealBonus.Kind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }
}
