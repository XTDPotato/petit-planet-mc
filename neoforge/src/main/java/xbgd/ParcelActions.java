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
    private static final Map<UUID, Long> active = new HashMap<>();
    private static final AttributeModifier LOCK = new AttributeModifier(
            Xbgd.id("parcel_action"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    static boolean busy(ServerPlayer player) {
        return active.containsKey(player.getUUID()) || ShoreCapture.motion(player) != null;
    }

    static int duration(boolean pickup) {
        return pickup ? PICKUP_DURATION : DROP_DURATION;
    }

    static void begin(ServerPlayer player, boolean pickup) {
        Showcase.stop(player);
        long now = player.level().getGameTime();
        active.put(player.getUUID(), now + duration(pickup));
        for (var attribute : java.util.List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var instance = player.getAttribute(attribute);
            if (instance != null) instance.addTransientModifier(LOCK);
        }
        player.setSprinting(false);
        MealNetwork.syncParcel(player, now, pickup);
    }

    static void tick(ServerPlayer player) {
        Long until = active.get(player.getUUID());
        if (until != null && (!player.isAlive() || player.level().getGameTime() >= until)) clear(player);
    }

    static void clear(ServerPlayer player) {
        if (active.remove(player.getUUID()) == null) return;
        for (var attribute : java.util.List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var instance = player.getAttribute(attribute);
            if (instance != null) instance.removeModifier(LOCK.id());
        }
    }

    static void drop(ServerPlayer player, int slot, int amount) {
        if (busy(player) || amount <= 0 || amount > 4096) return;
        var stacks = new ArrayList<ItemStack>();
        var meal = MealState.Meal.fromSlot(slot);
        if (meal != null) {
            var meals = Xbgd.state(player);
            int count = meals.count(meal).min(java.math.BigInteger.valueOf(amount)).intValue();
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
        if (entry != null && GroundParcel.drop(player, storage.stacks(entry, amount))) {
            storage.subtract(entry, amount);
            Xbgd.saveBackpack(player, storage);
            if (BackpackTools.anchorSlot(player) == slot && storage.get(slot) == null) BackpackTools.clear(player);
            MealNetwork.sync(player, Xbgd.state(player));
        }
    }

    static void syncSlot(ServerPlayer player, int slot) {
        player.connection.send(new ClientboundContainerSetSlotPacket(-2, 0, slot, player.getInventory().getItem(slot).copy()));
    }
}
