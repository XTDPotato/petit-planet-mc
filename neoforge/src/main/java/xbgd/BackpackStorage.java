package xbgd;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

final class BackpackStorage {
    record Entry(int slot, ItemStack stack, long count) {}

    private final LinkedHashMap<Integer, Entry> entries = new LinkedHashMap<>();
    private int nextSlot = -2;
    ItemStack letter = ItemStack.EMPTY;

    Iterable<Entry> entries() { return entries.values(); }
    Entry get(int slot) { return entries.get(slot); }

    void add(ItemStack stack) {
        if (StarRewards.isStar(stack)) {
            // A slot is a single, independently claimable star, even when two rewards match.
            for (int i=0; i<stack.getCount(); i++) {
                int slot = nextSlot--;
                entries.put(slot, new Entry(slot, StarRewards.seal(stack), 1));
            }
            return;
        }
        stack = CatchSizes.stackIdentity(stack);
        for (var entry : entries.values()) {
            var stored = CatchSizes.stackIdentity(entry.stack());
            if (!ItemStack.isSameItemSameComponents(stored, stack)) continue;
            entries.put(entry.slot(), new Entry(entry.slot(), stored, entry.count() + stack.getCount()));
            return;
        }
        int slot = nextSlot--;
        entries.put(slot, new Entry(slot, stack.copyWithCount(1), stack.getCount()));
    }

    List<ItemStack> stacks(Entry entry, int amount) {
        var stacks = new ArrayList<ItemStack>();
        int count = (int) Math.min(amount, entry.count());
        int maxStack = entry.stack().getMaxStackSize();
        for (int remaining = count; remaining > 0; remaining -= maxStack) {
            stacks.add(entry.stack().copyWithCount(Math.min(maxStack, remaining)));
        }
        return stacks;
    }

    void subtract(Entry entry, int amount) {
        long count = entry.count() - amount;
        if (count <= 0) entries.remove(entry.slot());
        else entries.put(entry.slot(), new Entry(entry.slot(), entry.stack(), count));
    }

    void remove(Entry entry) { entries.remove(entry.slot()); }

    boolean sealLegacyStars() {
        boolean changed = false;
        for (var entry : List.copyOf(entries.values())) {
            if (!StarRewards.isStar(entry.stack()) || !StarRewards.contents(entry.stack()).isEmpty()) continue;
            entries.put(entry.slot(), new Entry(entry.slot(), StarRewards.seal(entry.stack()), 1));
            for (long i = 1; i < entry.count(); i++) add(entry.stack());
            changed = true;
        }
        return changed;
    }

    CompoundTag save(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        var items = new ListTag();
        for (var entry : entries.values()) {
            var item = new CompoundTag();
            item.putInt("Slot", entry.slot());
            item.putLong("Count", entry.count());
            item.put("Stack", entry.stack().save(registries));
            items.add(item);
        }
        if (!letter.isEmpty()) tag.put("StarLetter", letter.save(registries));
        tag.put("Items", items);
        tag.putInt("NextSlot", nextSlot);
        return tag;
    }

    static BackpackStorage load(CompoundTag tag, HolderLookup.Provider registries) {
        var storage = new BackpackStorage();
        if (tag.contains("StarLetter", Tag.TAG_COMPOUND))
            storage.letter = ItemStack.parse(registries, tag.get("StarLetter"))
                    .filter(GroundParcel::belongs).orElse(ItemStack.EMPTY);
        storage.nextSlot = Math.min(-2, tag.getInt("NextSlot"));
        for (Tag itemTag : tag.getList("Items", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) itemTag;
            int slot = item.getInt("Slot");
            long count = item.getLong("Count");
            if (slot >= -1 || count <= 0) continue;
            ItemStack.parse(registries, item.get("Stack")).filter(GroundParcel::belongs).ifPresent(stack -> {
                storage.entries.put(slot, new Entry(slot, stack.copyWithCount(1), count));
                storage.nextSlot = Math.min(storage.nextSlot, slot - 1);
            });
        }
        return storage;
    }
}
