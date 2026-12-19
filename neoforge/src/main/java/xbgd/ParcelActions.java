package xbgd;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class ParcelActions {
    static final int DROP_DURATION = 20;
    static final int PICKUP_DURATION = 10;
    static final int WEED_DURATION = 16;
    private static final Map<UUID, Long> active = new HashMap<>();
    private static final AttributeModifier LOCK = new AttributeModifier(
            Xbgd.id("parcel_action"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    static boolean active(ServerPlayer player) { return active.containsKey(player.getUUID()); }

    static boolean busy(ServerPlayer player) {
        return active(player) || ShoreCapture.motion(player) != null || NetCapture.inspecting(player)
                || ShoreKnockdown.active(player) || ShovelGround.busy(player) || PickMining.busy(player);
    }

    static boolean canPickUp(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !busy(player) && !Fishing.busy(player)
                && !Exhaustion.active(player);
    }

    static int duration(boolean pickup) {
        return pickup ? PICKUP_DURATION : DROP_DURATION;
    }

    static void begin(ServerPlayer player, boolean pickup) {
        begin(player, pickup, false);
    }

    static void beginWeed(ServerPlayer player) {
        begin(player, true, true);
    }

    private static void begin(ServerPlayer player, boolean pickup, boolean weed) {
        // The pickup pose temporarily hides tools. Only put away displayed food or specimens.
        Showcase.stopNonTool(player);
        long now = player.level().getGameTime();
        active.put(player.getUUID(), now + (weed ? WEED_DURATION : duration(pickup)));
        for (var attribute : java.util.List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var instance = player.getAttribute(attribute);
            if (instance != null) instance.addTransientModifier(LOCK);
        }
        player.setSprinting(false);
        MealNetwork.syncParcel(player, now, pickup, weed);
    }

    static void tick(ServerPlayer player) {
        Long until = active.get(player.getUUID());
        if (until != null && (!player.isAlive() || player.level().getGameTime() >= until)) clear(player);
    }

    static void clear(ServerPlayer player) {
        DecorationPickup.clear(player);
        if (active.remove(player.getUUID()) == null) return;
        for (var attribute : java.util.List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var instance = player.getAttribute(attribute);
            if (instance != null) instance.removeModifier(LOCK.id());
        }
    }

    static void drop(ServerPlayer player, int slot, int part, int amount) {
        if (busy(player) || amount <= 0 || amount > BagStacks.LIMIT) return;
        var stacks = new ArrayList<ItemStack>();
        var meal = MealState.Meal.fromSlot(slot);
        if (meal != null) {
            var meals = Xbgd.state(player);
            if (amount > BagStacks.count(meals.count(meal), part)) return;
            int count = amount;
            for (int remaining = count; remaining > 0; remaining -= 64) {
                stacks.add(new ItemStack(meal.item(), Math.min(remaining, 64)));
            }
            if (GroundParcel.drop(player, stacks)) {
                meals.subtract(meal, count);
                Xbgd.commit(player, meals);
            }
            return;
        }
        var storage = Xbgd.backpack(player);
        var entry = storage.get(slot);
        if (entry != null && amount <= BagStacks.count(java.math.BigInteger.valueOf(entry.count()), part)
                && GroundParcel.drop(player, storage.stacks(entry, amount))) {
            storage.subtract(entry, amount);
            Xbgd.saveBackpack(player, storage);
            if (BackpackTools.anchorSlot(player) == slot && storage.get(slot) == null) BackpackTools.clear(player);
            Xbgd.commit(player, Xbgd.state(player));
        }
    }

    static void syncSlot(ServerPlayer player, int slot) {
        player.connection.send(new ClientboundContainerSetSlotPacket(-2, 0, slot, player.getInventory().getItem(slot).copy()));
    }
}
