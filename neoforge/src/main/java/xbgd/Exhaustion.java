package xbgd;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class Exhaustion {
    static final int DURATION_TICKS = 20;
    private static final Map<UUID, Long> starts = new HashMap<>();

    private Exhaustion() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(Exhaustion::tick);
        NeoForge.EVENT_BUS.addListener(Exhaustion::attack);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactBlock);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactItem);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactEntity);
        NeoForge.EVENT_BUS.addListener(Exhaustion::interactEntitySpecific);
    }

    static void start(ServerPlayer player) {
        long now = player.level().getGameTime();
        starts.put(player.getUUID(), now);
        MealNetwork.syncExhaustion(player, now);
    }

    static boolean active(ServerPlayer player) {
        Long start = starts.get(player.getUUID());
        return start != null && player.level().getGameTime() - start < DURATION_TICKS;
    }

    static long startTick(ServerPlayer player) {
        return starts.getOrDefault(player.getUUID(), -1L);
    }

    static void clear(Player player) {
        starts.remove(player.getUUID());
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Long start = starts.get(player.getUUID());
        if (start == null) return;
        long elapsed = player.level().getGameTime() - start;
        if (elapsed >= DURATION_TICKS || !player.isAlive()) {
            starts.remove(player.getUUID());
            return;
        }
        Vec3 velocity = player.getDeltaMovement();
        player.setDeltaMovement(0, velocity.y, 0);
        player.setSprinting(false);
        player.stopUsingItem();
    }

    private static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && active(player)) event.setCanceled(true);
    }

    private static void interactBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && active(player)) event.setCanceled(true);
    }

    private static void interactItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player && active(player)) event.setCanceled(true);
    }

    private static void interactEntity(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() instanceof ServerPlayer player && active(player)) event.setCanceled(true);
    }

    private static void interactEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getEntity() instanceof ServerPlayer player && active(player)) event.setCanceled(true);
    }
}
