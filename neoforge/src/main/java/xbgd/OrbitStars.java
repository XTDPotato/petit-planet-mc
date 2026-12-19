package xbgd;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Collection;

final class OrbitStars {
    static final int FIXED = -1;
    private static final int DEFAULT_SECONDS = 3;

    record Cue(ResourceLocation dimension, int entityId, Vec3 pos, int ticks) implements CustomPacketPayload {
        static final Type<Cue> TYPE = new Type<>(Xbgd.id("orbit_stars"));
        static final StreamCodec<RegistryFriendlyByteBuf, Cue> CODEC = StreamCodec.of(
                (buf, cue) -> {
                    buf.writeResourceLocation(cue.dimension);
                    buf.writeVarInt(cue.entityId);
                    if (cue.entityId == FIXED) {
                        buf.writeDouble(cue.pos.x);
                        buf.writeDouble(cue.pos.y);
                        buf.writeDouble(cue.pos.z);
                    }
                    buf.writeVarInt(cue.ticks);
                }, buf -> {
                    var dimension = buf.readResourceLocation();
                    int entity = buf.readVarInt();
                    var pos = entity == FIXED ? new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()) : Vec3.ZERO;
                    return new Cue(dimension, entity, pos, buf.readVarInt());
                });

        @Override public Type<Cue> type() { return TYPE; }
    }

    static void register(IEventBus bus) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1")
                .playToClient(Cue.TYPE, Cue.CODEC, (cue, context) -> ClientOrbitStars.show(cue)));
        NeoForge.EVENT_BUS.addListener(OrbitStars::commands);
    }

    private static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("petitplanet_stars").requires(source -> source.hasPermission(2))
                .then(Commands.literal("at").then(Commands.argument("pos", Vec3Argument.vec3(false))
                        .executes(ctx -> at(ctx.getSource(), Vec3Argument.getVec3(ctx, "pos"), DEFAULT_SECONDS))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 60))
                                .executes(ctx -> at(ctx.getSource(), Vec3Argument.getVec3(ctx, "pos"),
                                        IntegerArgumentType.getInteger(ctx, "seconds"))))))
                .then(Commands.literal("follow").then(Commands.argument("targets", EntityArgument.entities())
                        .executes(ctx -> follow(ctx.getSource(), EntityArgument.getEntities(ctx, "targets"), DEFAULT_SECONDS))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 60))
                                .executes(ctx -> follow(ctx.getSource(), EntityArgument.getEntities(ctx, "targets"),
                                        IntegerArgumentType.getInteger(ctx, "seconds")))))));
    }

    private static int at(CommandSourceStack source, Vec3 pos, int seconds) {
        var level = source.getLevel();
        var cue = new Cue(level.dimension().location(), FIXED, pos, seconds * 20);
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, 64, cue);
        source.sendSuccess(() -> Component.translatable("commands.xbgd.stars.at", seconds), false);
        return 1;
    }

    private static int follow(CommandSourceStack source, Collection<? extends Entity> targets, int seconds) {
        for (var target : targets) {
            var cue = new Cue(target.level().dimension().location(), target.getId(), Vec3.ZERO, seconds * 20);
            if (target instanceof ServerPlayer) PacketDistributor.sendToPlayersTrackingEntityAndSelf(target, cue);
            else PacketDistributor.sendToPlayersTrackingEntity(target, cue);
        }
        source.sendSuccess(() -> Component.translatable("commands.xbgd.stars.follow", targets.size(), seconds), false);
        return targets.size();
    }
}
