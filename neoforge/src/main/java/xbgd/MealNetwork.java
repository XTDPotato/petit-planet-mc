package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.HashSet;
import java.util.Set;

final class MealNetwork {
    static MealState clientState = new MealState();
    static BackpackStorage clientBackpack = new BackpackStorage();
    static Set<String> clientDonated = Set.of();

    enum Action { EAT, CARRY, REMOVE, READY, RELEASE, CANCEL, PICKUP, SHOWCASE, STOW_SHOWCASE, PICKUP_NEARBY, EQUIP_TOOL, CONFIRM_EAT, EAT_ITEM, EAT_HELD, CONFIRM_EAT_HELD, SET_PICKUP_RANGE, ROD_PRESS, ROD_RELEASE, ROD_CANCEL, ROD_INSPECTION_DONE, NET_SWEEP, SHORE_INSPECTION_DONE, NET_INSPECTION_DONE, NET_READY, PICKUP_WEED, SHOVEL_WORK, PICK_WORK, EXHAUSTED_PRESS, TOGGLE_CARRIED, OPEN_STAR, CLAIM_STAR, CRAFT_FURNITURE }

    record PickMotion(int player, long start, PickMining.Kind kind) implements CustomPacketPayload {
        static final Type<PickMotion> TYPE = new Type<>(Xbgd.id("pick_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, PickMotion> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeVarInt(msg.player); buf.writeVarLong(msg.start); buf.writeEnum(msg.kind); },
                buf -> new PickMotion(buf.readVarInt(), buf.readVarLong(), buf.readEnum(PickMining.Kind.class)));
        @Override public Type<PickMotion> type() { return TYPE; }
    }

    record ShovelMotion(int player, BlockPos target, long start, ShovelGround.Stroke stroke, int tier) implements CustomPacketPayload {
        static final Type<ShovelMotion> TYPE = new Type<>(Xbgd.id("shovel_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, ShovelMotion> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.player);
                    buf.writeBlockPos(msg.target);
                    buf.writeVarLong(msg.start);
                    buf.writeEnum(msg.stroke);
                    buf.writeVarInt(msg.tier);
                },
                buf -> new ShovelMotion(buf.readVarInt(), buf.readBlockPos(), buf.readVarLong(), buf.readEnum(ShovelGround.Stroke.class), buf.readVarInt()));
        @Override public Type<ShovelMotion> type() { return TYPE; }
    }

    record PlantingMotion(int player, long start, ItemStack stack, int tier) implements CustomPacketPayload {
        static final Type<PlantingMotion> TYPE = new Type<>(Xbgd.id("planting_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, PlantingMotion> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.player);
                    buf.writeVarLong(msg.start);
                    ItemStack.STREAM_CODEC.encode(buf, msg.stack);
                    buf.writeVarInt(msg.tier);
                },
                buf -> new PlantingMotion(buf.readVarInt(), buf.readVarLong(), ItemStack.STREAM_CODEC.decode(buf), buf.readVarInt()));
        @Override public Type<PlantingMotion> type() { return TYPE; }
    }

    record OreRevealed(BlockPos pos, long start, int player) implements CustomPacketPayload {
        static final Type<OreRevealed> TYPE = new Type<>(Xbgd.id("ore_revealed"));
        static final StreamCodec<RegistryFriendlyByteBuf, OreRevealed> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeBlockPos(msg.pos); buf.writeVarLong(msg.start); buf.writeVarInt(msg.player); },
                buf -> new OreRevealed(buf.readBlockPos(), buf.readVarLong(), buf.readVarInt()));
        @Override public Type<OreRevealed> type() { return TYPE; }
    }

    record Dialog(String text, String accept, String cancel, int eatSlot) implements CustomPacketPayload {
        Dialog(String text, String accept, String cancel, boolean eatSoup) {
            this(text, accept, cancel, eatSoup ? -1 : 0);
        }
        static final Type<Dialog> TYPE = new Type<>(Xbgd.id("dialog"));
        static final StreamCodec<RegistryFriendlyByteBuf, Dialog> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeUtf(msg.text, 4096);
                    buf.writeUtf(msg.accept, 128);
                    buf.writeUtf(msg.cancel, 128);
                    buf.writeVarInt(msg.eatSlot);
                },
                buf -> new Dialog(buf.readUtf(4096), buf.readUtf(128), buf.readUtf(128), buf.readVarInt()));
        boolean eatSoup() { return eatSlot == -1; }
        @Override public Type<Dialog> type() { return TYPE; }
    }

    record ShowcaseMotion(int playerId, int slot, ItemStack item, long count, long start,
                          int phase, float from) implements CustomPacketPayload {
        static final Type<ShowcaseMotion> TYPE = new Type<>(Xbgd.id("showcase_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, ShowcaseMotion> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.playerId);
                    buf.writeVarInt(msg.slot);
                    ItemStack.STREAM_CODEC.encode(buf, msg.item);
                    buf.writeVarLong(msg.count);
                    buf.writeVarLong(msg.start);
                    buf.writeVarInt(msg.phase);
                    buf.writeFloat(msg.from);
                },
                buf -> new ShowcaseMotion(buf.readVarInt(), buf.readVarInt(), ItemStack.STREAM_CODEC.decode(buf),
                        buf.readVarLong(), buf.readVarLong(), buf.readVarInt(), buf.readFloat()));

        @Override public Type<ShowcaseMotion> type() { return TYPE; }
    }

    record LampRequest(BlockPos pos, boolean lit) implements CustomPacketPayload {
        static final Type<LampRequest> TYPE = new Type<>(Xbgd.id("lamp"));
        static final StreamCodec<RegistryFriendlyByteBuf, LampRequest> CODEC = StreamCodec.of(
                (buf,msg) -> { buf.writeBlockPos(msg.pos); buf.writeBoolean(msg.lit); },
                buf -> new LampRequest(buf.readBlockPos(),buf.readBoolean()));
        @Override public Type<LampRequest> type() { return TYPE; }
    }

    record DropRequest(int slot, int part, int amount) implements CustomPacketPayload {
        static final Type<DropRequest> TYPE = new Type<>(Xbgd.id("parcel_drop"));
        static final StreamCodec<RegistryFriendlyByteBuf, DropRequest> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeVarInt(msg.slot); buf.writeVarInt(msg.part); buf.writeVarInt(msg.amount); },
                buf -> new DropRequest(buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
        @Override public Type<DropRequest> type() { return TYPE; }
    }

    record ParcelMotion(int playerId, long start, boolean pickup, boolean weed) implements CustomPacketPayload {
        static final Type<ParcelMotion> TYPE = new Type<>(Xbgd.id("parcel_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, ParcelMotion> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeVarInt(msg.playerId); buf.writeVarLong(msg.start); buf.writeBoolean(msg.pickup); buf.writeBoolean(msg.weed); },
                buf -> new ParcelMotion(buf.readVarInt(), buf.readVarLong(), buf.readBoolean(), buf.readBoolean()));
        int duration() { return weed ? ParcelActions.WEED_DURATION : ParcelActions.duration(pickup); }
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

    record ExhaustionMotion(int playerId, long start) implements CustomPacketPayload {
        static final Type<ExhaustionMotion> TYPE = new Type<>(Xbgd.id("exhaustion_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, ExhaustionMotion> CODEC = StreamCodec.of(
                (buffer, message) -> {
                    buffer.writeVarInt(message.playerId);
                    buffer.writeVarLong(message.start);
                },
                buffer -> new ExhaustionMotion(buffer.readVarInt(), buffer.readVarLong()));

        @Override public Type<ExhaustionMotion> type() { return TYPE; }
    }

    record TongsSnapshot(int playerId, int toolSlot, long time, TongsMotion motion) implements CustomPacketPayload {
        static final Type<TongsSnapshot> TYPE = new Type<>(Xbgd.id("tongs_motion"));
        static final StreamCodec<RegistryFriendlyByteBuf, TongsSnapshot> CODEC = StreamCodec.of(
                (buffer, message) -> {
                    buffer.writeVarInt(message.playerId);
                    buffer.writeVarInt(message.toolSlot);
                    buffer.writeVarLong(message.time);
                    buffer.writeBoolean(message.motion != null);
                    if (message.motion != null) {
                        buffer.writeVarLong(message.motion.ready());
                        buffer.writeVarLong(message.motion.release());
                        buffer.writeVarInt(message.motion.caughtSize());
                        buffer.writeBoolean(message.motion.caughtVariant());
                        buffer.writeUtf(message.motion.caughtSpecies(), 64);
                        buffer.writeEnum(message.motion.inspection());
                        buffer.writeVarLong(message.motion.finishAt());
                        buffer.writeBoolean(message.motion.radiant());
                    }
                }, buffer -> new TongsSnapshot(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarLong(), buffer.readBoolean()
                        ? new TongsMotion(buffer.readVarLong(), buffer.readVarLong(), buffer.readVarInt(),
                        buffer.readBoolean(), buffer.readUtf(64), buffer.readEnum(ShoreInspection.class),
                        buffer.readVarLong(), buffer.readBoolean()) : null));

        @Override public Type<TongsSnapshot> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("35");
        registrar.playToClient(PickMotion.TYPE, PickMotion.CODEC, (msg, context) -> ClientPick.sync(msg));
        registrar.playToClient(ShovelMotion.TYPE, ShovelMotion.CODEC, (msg, context) -> ClientShovel.sync(msg));
        registrar.playToClient(PlantingMotion.TYPE, PlantingMotion.CODEC, (msg, context) -> ClientShovel.sync(msg));
        registrar.playToClient(OreRevealed.TYPE, OreRevealed.CODEC, (msg, context) -> ClientShovel.reveal(msg));
        DialogChannel.register(registrar);
        registrar.playToServer(Fishing.Land.TYPE,Fishing.Land.CODEC,(v,c)->Fishing.land((ServerPlayer)c.player(),v));
        registrar.playToClient(Fishing.Catch.TYPE,Fishing.Catch.CODEC,(v,c)->ClientFishing.caught(v));
        registrar.playToServer(MarketRequest.TYPE,MarketRequest.CODEC,(r,c)->{
            if (r.action().startsWith("farm")) FarmStation.act((ServerPlayer)c.player(),r);
            else Market.act((ServerPlayer)c.player(),r);
        });
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()) return;
            if (ShoreKnockdown.active(player)) return;
            var tongs = ShoreCapture.motion(player);
            if (tongs != null && tongs.inspecting() && request.action != Action.SHORE_INSPECTION_DONE) return;
            if (NetCapture.inspecting(player) && request.action != Action.NET_INSPECTION_DONE) return;
            if (ShovelGround.busy(player) && request.action != Action.EXHAUSTED_PRESS) return;
            if (PickMining.busy(player) && request.action != Action.PICK_WORK
                    && request.action != Action.EXHAUSTED_PRESS) return;
            if (Fishing.busy(player) && request.action!=Action.ROD_PRESS && request.action!=Action.ROD_RELEASE
                    && request.action!=Action.ROD_CANCEL && request.action!=Action.ROD_INSPECTION_DONE) return;
            switch (request.action) {
                case EXHAUSTED_PRESS -> Exhaustion.toolPress(player);
                case ROD_PRESS, ROD_RELEASE, ROD_CANCEL -> Fishing.input(player, request.action);
                case ROD_INSPECTION_DONE -> Fishing.completeInspection(player, request.value());
                case SHORE_INSPECTION_DONE -> ShoreCapture.finishInspection(player, request.value());
                case NET_SWEEP -> NetCapture.start(player);
                case SHOVEL_WORK -> {
                    if (request.value == 0) ShovelGround.start(player);
                    else if (request.value == PrecisionPlanting.HARVEST_REQUEST) PrecisionPlanting.harvest(player);
                    else if (request.value > 0) PrecisionPlanting.apply(player, request.value - 1);
                }
                case PICK_WORK -> PickMining.input(player, request.value());
                case NET_READY -> {
                    if (request.value() == 2) NetCapture.press(player);
                    else NetCapture.ready(player, request.value() == 1);
                }
                case NET_INSPECTION_DONE -> NetCapture.finishInspection(player, request.value());
                case SET_PICKUP_RANGE -> PickupRange.set(player,request.value());
                case READY, RELEASE, CANCEL -> {
                    if (!ParcelActions.busy(player) || ShoreCapture.motion(player) != null)
                        ShoreCapture.input(player, request.action, request.value());
                }
                case PICKUP -> {
                    if (player.level().getEntity(request.value()) instanceof GroundParcel parcel) parcel.pickUp(player);
                }
                case PICKUP_NEARBY -> GroundParcel.pickUpNearby(player);
                case PICKUP_WEED -> WeedPatch.pickUp(player);
                case EQUIP_TOOL -> BackpackTools.equip(player, request.value());
                case SHOWCASE -> Showcase.start(player, request.value());
                case STOW_SHOWCASE -> Showcase.stopNonTool(player);
                case CONFIRM_EAT -> Xbgd.confirmFullMeal(player, request.value());
                case CRAFT_FURNITURE -> Furniture.craft(player,request.value());
                case OPEN_STAR -> { } // Reserved wire id. Preview uses the synchronized star.
                case CLAIM_STAR -> StarRewards.claim(player, request.value());
                case EAT_ITEM -> Xbgd.eatBackpackMeal(player, request.value());
                case EAT_HELD -> Xbgd.eatHeldItem(player, request.value(), false);
                case CONFIRM_EAT_HELD -> {
                    if (request.value() < -1)
                        Xbgd.eatStored(player, request.value(), true);
                    else Xbgd.eatHeldItem(player, request.value(), true);
                }
                default -> Xbgd.handleMeal(player, request);
            }
        });
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC, (snapshot, context) -> {
            clientState = MealState.load(snapshot.data);
            CoinCounter.receive(clientState.coins());
            clientBackpack = BackpackStorage.load(snapshot.data.getCompound(Xbgd.BACKPACK), context.player().registryAccess());
            var donated = new HashSet<String>();
            for (var id : snapshot.data.getList(Museum.DONATED, Tag.TAG_STRING)) donated.add(id.getAsString());
            clientDonated = Set.copyOf(donated);
            ClientMeals.syncStrength(clientState);
        });
        registrar.playToClient(TongsSnapshot.TYPE, TongsSnapshot.CODEC,
                (snapshot, context) -> ClientTongs.sync(snapshot));
        registrar.playToClient(NetCapture.Motion.TYPE, NetCapture.Motion.CODEC,
                (motion, context) -> ClientNet.sync(motion));
        registrar.playToClient(NetCapture.Inspection.TYPE, NetCapture.Inspection.CODEC,
                (motion, context) -> ClientNet.sync(motion));
        registrar.playToClient(CatchJournal.Notice.TYPE, CatchJournal.Notice.CODEC,
                (notice, context) -> ClientCatchNotice.enqueue(notice));
        registrar.playToClient(ExhaustionMotion.TYPE, ExhaustionMotion.CODEC,
                (motion, context) -> ClientExhaustion.sync(motion));
        registrar.playToServer(DropRequest.TYPE, DropRequest.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player && player.isAlive() && !player.isSpectator()) {
                ParcelActions.drop(player, request.slot, request.part, request.amount);
            }
        });
        registrar.playToServer(DecorationPickup.Request.TYPE, DecorationPickup.Request.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player) DecorationPickup.handle(player,request);
        });
        registrar.playToServer(LampRequest.TYPE, LampRequest.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player) LampBlock.use(player,request);
        });
        registrar.playToServer(Placement.Request.TYPE, Placement.Request.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player) Placement.confirm(player, request);
        });
        registrar.playToClient(ParcelMotion.TYPE, ParcelMotion.CODEC,
                (motion, context) -> ClientParcels.sync(motion));
        registrar.playToClient(ShowcaseMotion.TYPE, ShowcaseMotion.CODEC, (motion, context) -> ClientShowcase.sync(motion));
        registrar.playToClient(Dialog.TYPE, Dialog.CODEC, (dialog, context) -> ClientDialogScreen.open(dialog));
    }

    static void send(Action action, int value) {
        PacketDistributor.sendToServer(new Request(action, value));
    }

    static void syncShovel(ServerPlayer player, BlockPos target, long start, ShovelGround.Stroke stroke, int tier) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new ShovelMotion(player.getId(), target, start, stroke, tier));
    }

    static void syncPlanting(ServerPlayer player, long start, ItemStack stack, int tier) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new PlantingMotion(player.getId(), start, stack, tier));
    }

    static void syncPick(ServerPlayer player, long start, PickMining.Kind kind) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new PickMotion(player.getId(), start, kind));
    }

    static void revealOre(ServerPlayer player, BlockPos pos, long start) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new OreRevealed(pos, start, player.getId()));
    }

    static void drop(int slot, int part, int amount) {
        PacketDistributor.sendToServer(new DropRequest(slot, part, amount));
    }

    static void openDialog(ServerPlayer player, Dialog dialog) {
        PacketDistributor.sendToPlayer(player, dialog);
    }

    static void syncParcel(ServerPlayer player, long start, boolean pickup, boolean weed) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new ParcelMotion(player.getId(), start, pickup, weed));
    }

    static void syncShowcase(ServerPlayer player, int slot, ItemStack item, long count, long start, int phase, float from) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new ShowcaseMotion(player.getId(), slot, item, count, start, phase, from));
    }

    static void trackShowcase(ServerPlayer observer, ServerPlayer player, int slot, ItemStack item,
                              long count, long start, int phase, float from) {
        PacketDistributor.sendToPlayer(observer, new ShowcaseMotion(player.getId(), slot, item, count, start, phase, from));
    }

    static void sync(ServerPlayer player, MealState state) {
        if (!NetworkRegistry.hasChannel(player.connection, Snapshot.TYPE.id())) return;
        var data = state.save();
        data.put(Xbgd.BACKPACK, player.getPersistentData().getCompound(Xbgd.BACKPACK).copy());
        data.put(Museum.DONATED, Museum.donated(player));
        PacketDistributor.sendToPlayer(player, new Snapshot(data));
    }

    static void syncTongs(ServerPlayer player, TongsMotion motion) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new TongsSnapshot(player.getId(), BackpackTools.anchorSlot(player), player.level().getGameTime(), motion));
    }

    static void syncExhaustion(ServerPlayer player, long start) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new ExhaustionMotion(player.getId(), start));
    }

    static void trackExhaustion(ServerPlayer observer, ServerPlayer target, long start) {
        PacketDistributor.sendToPlayer(observer, new ExhaustionMotion(target.getId(), start));
    }

    static void trackTongs(ServerPlayer observer, ServerPlayer target) {
        TongsMotion motion = ShoreCapture.motion(target);
        int toolSlot = BackpackTools.anchorSlot(target);
        if (motion != null || toolSlot != 0) {
            PacketDistributor.sendToPlayer(observer,
                    new TongsSnapshot(target.getId(), toolSlot, target.level().getGameTime(), motion));
        }
    }
}
