package xbgd;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class ShoreKnockdown {
    static final int DURATION = 34;
    static final String CLIP = "animation.player.shore_knockdown";
    private static final AttributeModifier LOCK = new AttributeModifier(Xbgd.id("shore_knockdown"),
            -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final Map<ServerPlayer, Long> starts = new HashMap<>();

    private ShoreKnockdown() {}

    record Motion(int playerId, long start) implements CustomPacketPayload {
        static final Type<Motion> TYPE = new Type<>(Xbgd.id("shore_knockdown"));
        static final StreamCodec<RegistryFriendlyByteBuf, Motion> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.playerId);
                    buf.writeVarLong(msg.start);
                }, buf -> new Motion(buf.readVarInt(), buf.readVarLong()));

        @Override public Type<Motion> type() { return TYPE; }
    }

    static void register(IEventBus bus) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1")
                .playToClient(Motion.TYPE, Motion.CODEC, (msg, context) -> ClientKnockdown.sync(msg)));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) -> {
            if (event.getEntity() instanceof ServerPlayer observer
                    && event.getTarget() instanceof ServerPlayer target && active(target))
                PacketDistributor.sendToPlayer(observer, new Motion(target.getId(), starts.get(target)));
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            for (var it = starts.keySet().iterator(); it.hasNext();) {
                var player = it.next();
                if (player.getServer() != event.getServer()) continue;
                if (active(player)) Exhaustion.stop(player);
                else {
                    it.remove();
                    Exhaustion.lock(player, LOCK, false);
                }
            }
        });
        NeoForge.EVENT_BUS.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) clear(player);
        });
    }

    static void hit(ServerPlayer player) {
        if (!ShoreCapture.startlesShoreLife(player) || active(player)) return;
        long now = player.level().getGameTime();
        starts.put(player, now);
        Exhaustion.lock(player, LOCK, true);
        Exhaustion.stop(player);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Motion(player.getId(), now));
    }

    static boolean active(Player player) {
        if (!player.isAlive() || player.isSpectator()) return false;
        if (player.level().isClientSide) return ClientKnockdown.active(player);
        Long start = starts.get(player);
        return start != null && player.level().getGameTime() - start < DURATION;
    }

    private static void clear(ServerPlayer player) {
        if (starts.remove(player) != null) Exhaustion.lock(player, LOCK, false);
    }
}
