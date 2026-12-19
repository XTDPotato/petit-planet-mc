package xbgd;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.math.BigInteger;
import java.util.Arrays;

public final class MealState {
    public static final int SLOT_COUNT = 3;
    public static final int CATCH_COST = 2;

    public static final class Meal {
        private static final java.util.Map<String, Meal> byId = new java.util.LinkedHashMap<>();
        private static final Meal[] catalog;
        static {
            try (var reader = new java.io.InputStreamReader(java.util.Objects.requireNonNull(
                    Meal.class.getResourceAsStream("/xbgd-foods.json")), java.nio.charset.StandardCharsets.UTF_8)) {
                for (var node : com.google.gson.JsonParser.parseReader(reader).getAsJsonArray()) {
                    var obj = node.getAsJsonObject();
                    var meal = new Meal(obj.get("id").getAsString(), obj.get("strength").getAsInt(),
                            obj.get("quality").getAsInt(), byId.size());
                    byId.put(meal.id, meal);
                }
                catalog = byId.values().toArray(Meal[]::new);
            } catch (java.io.IOException ex) {
                throw new ExceptionInInitializerError(ex);
            }
        }
        public static final Meal MUSHROOM_SOUP = byId.get("mushroom_soup");
        public final String id;
        public final int strength;
        final int quality;
        private final int index;

        Meal(String id, int strength, int quality, int index) {
            this.id = id;
            this.strength = strength;
            this.quality = quality;
            this.index = index;
        }
        public int ordinal() { return index; }
        public static Meal[] values() { return catalog.clone(); }
        int slotId() { return this == MUSHROOM_SOUP ? -1 : index; }
        static Meal fromSlot(int slot) {
            if (slot == -1) return MUSHROOM_SOUP;
            return slot > 0 && slot < catalog.length ? catalog[slot] : null;
        }
        static Meal byId(String id) { return byId.get(id); }
        static Meal of(net.minecraft.world.item.ItemStack stack) {
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
            return id.getNamespace().equals(Xbgd.ID) ? byId.get(id.getPath()) : null;
        }
        net.minecraft.world.item.Item item() {
            return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id(id));
        }
    }

    private final BigInteger[] counts = new BigInteger[Meal.values().length];
    private final Meal[] slots = new Meal[SLOT_COUNT];
    private final int[] storedSlots = new int[SLOT_COUNT];

    int carriedId(int index) { return slots[index] == null ? storedSlots[index] : slots[index].slotId(); }

    boolean carriesId(int id) {
        return carriedSlot(id) >= 0;
    }

    int carriedSlot(int id) {
        for (int i = 0; i < SLOT_COUNT; i++) if (id != 0 && carriedId(i) == id) return i;
        return -1;
    }

    boolean carryStored(int id) {
        if (id >= -1 || carriesId(id)) return false;
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (carriedId(i) == 0) {
                storedSlots[i] = id;
                return true;
            }
        }
        return false;
    }

    int firstCarried() {
        for (int i = 0; i < SLOT_COUNT; i++) if (carriedId(i) != 0) return carriedId(i);
        return 0;
    }

    void prune(BackpackStorage storage) {
        for (int i = 0; i < SLOT_COUNT; i++)
            if (storedSlots[i] < -1 && storage.get(storedSlots[i]) == null) remove(i);
    }
    private int strength;
    private int coins;
    private int capacity = Meal.MUSHROOM_SOUP.strength;

    public MealState() {
        Arrays.fill(counts, BigInteger.ZERO);
    }

    public int strength() { return strength; }
    public int coins() { return coins; }

    boolean changeCoins(int delta) {
        long next = (long) coins + delta;
        if (next < 0 || next > Integer.MAX_VALUE) return false;
        coins = (int) next;
        return true;
    }
    public int capacity() { return capacity; }
    void changeStrength(int delta) {
        strength = Math.clamp((long) strength + delta, 0, capacity);
    }

    void setCapacity(int maximum, boolean refill) {
        capacity = maximum;
        strength = refill ? maximum : Math.min(strength, maximum);
    }
    public BigInteger count(Meal meal) { return counts[meal.ordinal()]; }
    public Meal slot(int index) { return slots[index]; }

    public void add(Meal meal, int amount) {
        if (amount > 0) counts[meal.ordinal()] = count(meal).add(BigInteger.valueOf(amount));
    }

    public void subtract(Meal meal, int amount) {
        if (amount <= 0) return;
        counts[meal.ordinal()] = count(meal).subtract(BigInteger.valueOf(amount)).max(BigInteger.ZERO);
        if (count(meal).signum() == 0) {
            for (int index = 0; index < slots.length; index++) if (slots[index] == meal) remove(index);
        }
    }

    public boolean carry(Meal meal) {
        if (meal.strength <= 0 || count(meal).signum() <= 0 || carries(meal)) return false;
        for (int index = 0; index < slots.length; index++) {
            if (carriedId(index) == 0) {
                slots[index] = meal;
                return true;
            }
        }
        return false;
    }

    public boolean carries(Meal meal) {
        return Arrays.asList(slots).contains(meal);
    }

    public void remove(int index) {
        if (index >= 0 && index < slots.length) {
            slots[index] = null;
            storedSlots[index] = 0;
        }
    }

    public Meal nextMeal() {
        for (Meal meal : slots) {
            if (meal != null && count(meal).signum() > 0) return meal;
        }
        return null;
    }

    public boolean eat() {
        Meal meal = nextMeal();
        if (meal == null || strength > 0) return false;
        consume(meal);
        capacity = meal.strength;
        strength = capacity;
        return true;
    }

    public boolean eat(Meal meal, boolean allowFull) {
        if (meal == null || count(meal).signum() <= 0 || (strength > 0 && !allowFull)) return false;
        consume(meal);
        capacity = meal.strength;
        strength = capacity;
        return true;
    }

    private void consume(Meal meal) {
        counts[meal.ordinal()] = count(meal).subtract(BigInteger.ONE);
        if (count(meal).signum() == 0) {
            for (int index = 0; index < slots.length; index++) if (slots[index] == meal) remove(index);
        }
    }

    public boolean canCatch() {
        return strength > 0;
    }

    public boolean spendForCatch() {
        if (!canCatch()) return false;
        strength = Math.max(0, strength - CATCH_COST);
        return true;
    }

    boolean spendForWork() {
        if (strength <= 0) return false;
        strength--;
        return true;
    }

    public void restore(int amount) {
        if (amount <= 0) return;
        capacity = amount;
        strength = amount;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("strength", strength);
        tag.putInt("coins", coins);
        tag.putInt("capacity", capacity);
        for (Meal meal : Meal.catalog) if (count(meal).signum() > 0) tag.putString(meal.id, count(meal).toString());
        for (int index = 0; index < slots.length; index++) {
            if (slots[index] != null) tag.putString("slot" + index, slots[index].id);
            else if (storedSlots[index] < -1) tag.putInt("storedSlot" + index, storedSlots[index]);
        }
        return tag;
    }

    public static MealState load(CompoundTag tag) {
        MealState state = new MealState();
        state.coins = Math.max(0, tag.getInt("coins"));
        if (tag.contains("capacity", Tag.TAG_INT)) state.capacity = Math.max(1, tag.getInt("capacity"));
        state.strength = Math.clamp(tag.getInt("strength"), 0, state.capacity);
        for (Meal meal : Meal.values()) {
            String count = tag.getString(meal.id);
            if (!count.isEmpty()) {
                try {
                    state.counts[meal.ordinal()] = new BigInteger(count).max(BigInteger.ZERO);
                } catch (NumberFormatException ignored) {
                    continue;
                }
            }
            for (int index = 0; index < SLOT_COUNT; index++) {
                if (state.count(meal).signum() > 0 && !state.carries(meal)
                        && meal.id.equals(tag.getString("slot" + index))) {
                    state.slots[index] = meal;
                }
            }
        }
        for (int i = 0; i < SLOT_COUNT; i++) {
            int id = tag.getInt("storedSlot" + i);
            if (id < -1 && state.slot(i) == null && !state.carriesId(id)) state.storedSlots[i] = id;
        }
        return state;
    }
}
