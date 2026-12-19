package xbgd;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.HashMap;
import java.util.Map;

final class Exhaustion {
    static final int DURATION_TICKS = 20;
    private static final AttributeModifier IMMOBILIZED = new AttributeModifier(Xbgd.id("exhaustion_lock"),
            -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final Map<ServerPlayer, Long> starts = new HashMap<>();

    private Exhaustion() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(Exhaustion::tick);
        NeoForge.EVENT_BUS.addListener(Exhaustion::attack);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactBlock);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactItem);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactEntity);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactEntitySpecific);
        NeoForge.EVENT_BUS.addListener(Exhaustion::leftClickBlock);
    }

    static void start(ServerPlayer player) {
        if (immobilized(player)) return;
        long now = player.level().getGameTime();
        starts.put(player, now);
        lock(player, IMMOBILIZED, true);
        stop(player);
        MealNetwork.syncExhaustion(player, now);
    }

    static boolean active(ServerPlayer player) {
        Long start = starts.get(player);
        return start != null && player.level().getGameTime() - start < DURATION_TICKS;
    }

    private static boolean immobilized(ServerPlayer player) {
        return active(player) || ShoreKnockdown.active(player) || PickMining.rebounding(player);
    }

    static boolean canWork(ServerPlayer player) {
        return !immobilized(player) && (player.isCreative() || Xbgd.state(player).strength() > 0);
    }

    static boolean onPress(ServerPlayer player, boolean enoughStrength) {
        if (immobilized(player)) return false;
        if (!enoughStrength) {
            start(player);
            DialogChannel.send(player, "translated_toast", "top|center 0 40", "message.xbgd.no_strength_hint");
            MealNetwork.sync(player, Xbgd.state(player));
            return false;
        }
        return true;
    }

    static void toolPress(ServerPlayer player) {
        var tongs = ShoreCapture.motion(player);
        if (!player.isAlive() || player.isSpectator() || player.isSwimming() || player.isFallFlying()
                || Fishing.busy(player) || ParcelActions.busy(player) || NetCapture.inspecting(player)
                || tongs != null && tongs.inspecting()) return;
        int strength = Xbgd.state(player).strength();
        if (Showcase.holdingRod(player)) {
            if (strength <= 1) onPress(player, false);
        } else if (NetCapture.equipped(player) || BackpackTools.hasTongs(player)) {
            if (strength == 0) onPress(player, false);
        } else if (strength == 0 && (Showcase.holdingPick(player) && !PickMining.busy(player)
                || !player.isCreative() && ShovelGround.holding(player))) {
            onPress(player, false);
        }
    }

    static void chargeWork(ServerPlayer player) {
        if (player.isCreative()) return;
        var meals = Xbgd.state(player);
        if (meals.spendForWork()) Xbgd.commit(player, meals, false);
    }

    static long startTick(ServerPlayer player) {
        return starts.getOrDefault(player, -1L);
    }

    static void clear(Player player) {
        if (starts.remove(player) != null && player instanceof ServerPlayer server) lock(server, IMMOBILIZED, false);
    }

    static void lock(ServerPlayer player, AttributeModifier modifier, boolean active) {
        for (var attribute : java.util.List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var instance = player.getAttribute(attribute);
            if (instance == null) continue;
            if (!active) instance.removeModifier(modifier.id());
            else if (!instance.hasModifier(modifier.id())) instance.addTransientModifier(modifier);
        }
    }

    private static void tick(ServerTickEvent.Post event) {
        for (var iterator = starts.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            var player = entry.getKey();
            if (player.getServer() != event.getServer()) continue;
            if (player.level().getGameTime() - entry.getValue() >= DURATION_TICKS || !player.isAlive()) {
                iterator.remove();
                lock(player, IMMOBILIZED, false);
            } else {
                stop(player);
            }
        }
    }

    static void stop(ServerPlayer player) {
        Vec3 velocity = player.getDeltaMovement();
        player.setDeltaMovement(0, Math.min(0, velocity.y), 0);
        player.setSprinting(false);
        player.stopUsingItem();
    }

    private static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && immobilized(player)) event.setCanceled(true);
    }

    private static void interactBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && immobilized(player)) event.setCanceled(true);
    }

    private static void leftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && PickMining.rebounding(player)) event.setCanceled(true);
    }

    private static void interactItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player && immobilized(player)) event.setCanceled(true);
    }

    private static void interactEntity(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() instanceof ServerPlayer player && immobilized(player)) event.setCanceled(true);
    }

    private static void interactEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getEntity() instanceof ServerPlayer player && immobilized(player)) event.setCanceled(true);
    }
}
