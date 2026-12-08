package xbgd;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class MealNetwork {
    static MealState clientState = new MealState();
    static BackpackStorage clientBackpack = new BackpackStorage();

    enum Action { EAT, CARRY, REMOVE, READY, RELEASE, CANCEL, PICKUP, SHOWCASE, STOW_SHOWCASE, PICKUP_NEARBY, EQUIP_TOOL }

    record ShowcaseMotion(int playerId, ItemStack item, long start, boolean stowing) implements CustomPacketPayload {
        static final Type<ShowcaseMotion> TYPE = new Type<>(Xbgd.id("showcase_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, ShowcaseMotion> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.playerId);
                    ItemStack.STREAM_CODEC.encode(buf, msg.item);
                    buf.writeVarLong(msg.start);
                    buf.writeBoolean(msg.stowing);
                },
                buf -> new ShowcaseMotion(buf.readVarInt(), ItemStack.STREAM_CODEC.decode(buf), buf.readVarLong(), buf.readBoolean()));

        @Override public Type<ShowcaseMotion> type() { return TYPE; }
    }

    record DropRequest(int slot, int amount) implements CustomPacketPayload {
        static final Type<DropRequest> TYPE = new Type<>(Xbgd.id("parcel_drop"));
        static final StreamCodec<RegistryFriendlyByteBuf, DropRequest> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeVarInt(msg.slot); buf.writeVarInt(msg.amount); },
                buf -> new DropRequest(buf.readVarInt(), buf.readVarInt()));
        @Override public Type<DropRequest> type() { return TYPE; }
    }

    record ParcelMotion(int playerId, long start, boolean pickup) implements CustomPacketPayload {
        static final Type<ParcelMotion> TYPE = new Type<>(Xbgd.id("parcel_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, ParcelMotion> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeVarInt(msg.playerId); buf.writeVarLong(msg.start); buf.writeBoolean(msg.pickup); },
                buf -> new ParcelMotion(buf.readVarInt(), buf.readVarLong(), buf.readBoolean()));
        @Override public Type<ParcelMotion> type() { return TYPE; }
    }

    record Request(Action action, int value) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(Xbgd.id("meal_request"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buffer, message) -> {
                    buffer.writeEnum(message.action);
                    buffer.writeVarInt(message.value);
                },
                buffer -> new Request(buffer.readEnum(Action.class), buffer.readVarInt()));

        @Override public Type<Request> type() { return TYPE; }
    }

    record Snapshot(CompoundTag data) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(Xbgd.id("meal_snapshot"));
        static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of(
                (buffer, message) -> buffer.writeNbt(message.data),
                buffer -> new Snapshot(buffer.readNbt()));

        @Override public Type<Snapshot> type() { return TYPE; }
    }

    record TongsSnapshot(int playerId, int toolSlot, TongsMotion motion) implements CustomPacketPayload {
        static final Type<TongsSnapshot> TYPE = new Type<>(Xbgd.id("tongs_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, TongsSnapshot> CODEC = StreamCodec.of(
                (buffer, message) -> {
                    buffer.writeVarInt(message.playerId);
                    buffer.writeVarInt(message.toolSlot);
                    buffer.writeBoolean(message.motion != null);
                    if (message.motion != null) {
                        buffer.writeVarLong(message.motion.ready());
                        buffer.writeVarLong(message.motion.release());
                        buffer.writeVarInt(message.motion.caughtSize());
                    }
                }, buffer -> new TongsSnapshot(buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean()
                        ? new TongsMotion(buffer.readVarLong(), buffer.readVarLong(), buffer.readVarInt()) : null));

        @Override public Type<TongsSnapshot> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("5");
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()) return;
            switch (request.action) {
                case READY, RELEASE, CANCEL -> {
                    if (!ParcelActions.busy(player) || ShoreCapture.motion(player) != null) ShoreCapture.input(player, request.action);
                }
                case PICKUP -> {
                    if (player.level().getEntity(request.value()) instanceof GroundParcel parcel) parcel.pickUp(player);
                }
                case PICKUP_NEARBY -> GroundParcel.pickUpNearby(player);
                case EQUIP_TOOL -> BackpackTools.equip(player, request.value());
                case SHOWCASE -> Showcase.start(player, request.value());
                case STOW_SHOWCASE -> Showcase.stop(player);
                default -> Xbgd.handleMeal(player, request);
            }
        });
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC, (snapshot, context) -> {
            clientState = MealState.load(snapshot.data);
            clientBackpack = BackpackStorage.load(snapshot.data.getCompound(Xbgd.BACKPACK), context.player().registryAccess());
            ClientMeals.syncStrength(clientState);
        });
        registrar.playToClient(TongsSnapshot.TYPE, TongsSnapshot.CODEC,
                (snapshot, context) -> ClientTongs.sync(snapshot));
        registrar.playToServer(DropRequest.TYPE, DropRequest.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player && player.isAlive() && !player.isSpectator()) {
                ParcelActions.drop(player, request.slot, request.amount);
            }
        });
        registrar.playToClient(ParcelMotion.TYPE, ParcelMotion.CODEC,
                (motion, context) -> ClientParcels.sync(motion));
        registrar.playToClient(ShowcaseMotion.TYPE, ShowcaseMotion.CODEC, (motion, context) -> ClientShowcase.sync(motion));
    }

    static void send(Action action, int value) {
        PacketDistributor.sendToServer(new Request(action, value));
    }

    static void drop(int slot, int amount) {
        PacketDistributor.sendToServer(new DropRequest(slot, amount));
    }

    static void syncParcel(ServerPlayer player, long start, boolean pickup) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new ParcelMotion(player.getId(), start, pickup));
    }

    static void syncShowcase(ServerPlayer player, ItemStack item, long start, boolean stowing) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new ShowcaseMotion(player.getId(), item, start, stowing));
    }

    static void trackShowcase(ServerPlayer observer, ServerPlayer player, ItemStack item, long start) {
        PacketDistributor.sendToPlayer(observer, new ShowcaseMotion(player.getId(), item, start, false));
    }

    static void sync(ServerPlayer player, MealState state) {
        var data = state.save();
        data.put(Xbgd.BACKPACK, player.getPersistentData().getCompound(Xbgd.BACKPACK).copy());
        PacketDistributor.sendToPlayer(player, new Snapshot(data));
    }

    static void syncTongs(ServerPlayer player, TongsMotion motion) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new TongsSnapshot(player.getId(), BackpackTools.anchorSlot(player), motion));
    }

    static void trackTongs(ServerPlayer observer, ServerPlayer target) {
        TongsMotion motion = ShoreCapture.motion(target);
        int toolSlot = BackpackTools.anchorSlot(target);
        if (motion != null || toolSlot != 0) {
            PacketDistributor.sendToPlayer(observer, new TongsSnapshot(target.getId(), toolSlot, motion));
        }
    }
}
