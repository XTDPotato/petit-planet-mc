package xbgd;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

final class CatchJournal {
    static final String STORAGE = "xbgd_catch_journal";

    enum Kind { UNLOCK, LEVEL_UP, RECORD, CAUGHT }
    record Result(Kind kind, int stars) {}

    record Notice(ItemStack stack, Kind kind, int stars) implements CustomPacketPayload {
        static final Type<Notice> TYPE = new Type<>(Xbgd.id("catch_notice"));
        static final StreamCodec<RegistryFriendlyByteBuf, Notice> CODEC = StreamCodec.of((buf, msg) -> {
            ItemStack.STREAM_CODEC.encode(buf, msg.stack);
            buf.writeEnum(msg.kind);
            buf.writeVarInt(msg.stars);
        }, buf -> new Notice(ItemStack.STREAM_CODEC.decode(buf), buf.readEnum(Kind.class), buf.readVarInt()));

        @Override public Type<Notice> type() { return TYPE; }
    }

    static Notice notice(ServerPlayer player, ItemStack stack, boolean known) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        var result = record(player.getPersistentData(), id, CatchSizes.size(stack), known);
        return new Notice(stack.copyWithCount(1), result.kind, result.stars);
    }

    static Notice pickup(ItemStack original, ItemStack remainder) {
        int received = original.getCount() - remainder.getCount();
        return received > 0 ? new Notice(original.copyWithCount(received), Kind.CAUGHT, 0) : null;
    }

    static void publish(ServerPlayer player, Notice notice) {
        if (notice != null) PacketDistributor.sendToPlayer(player, notice);
    }

    static Result record(CompoundTag player, String id, int size, boolean known) {
        var journal = player.getCompound(STORAGE);
        var entry = journal.getCompound(id);
        int best = entry.getInt("best");
        boolean first = !journal.contains(id) && !known;
        boolean record = !first && best > 0 && size > best;
        int previousStars = Math.clamp(entry.getInt("stars"), 1, 3);
        int stars = Math.min(3, previousStars + (record ? 1 : 0));
        entry.putInt("best", Math.max(best, size));
        entry.putInt("stars", stars);
        journal.put(id, entry);
        player.put(STORAGE, journal);
        return new Result(first ? Kind.UNLOCK : stars > previousStars ? Kind.LEVEL_UP
                : record ? Kind.RECORD : Kind.CAUGHT, stars);
    }
}
