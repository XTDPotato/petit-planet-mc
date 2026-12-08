package xbgd;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.math.BigInteger;
import java.util.Arrays;

public final class MealState {
    public static final int SLOT_COUNT = 3;
    public static final int CATCH_COST = 2;

    public enum Meal {
        MUSHROOM_SOUP("mushroom_soup", 30);

        public final String id;
        public final int strength;

        Meal(String id, int strength) {
            this.id = id;
            this.strength = strength;
        }
    }

    private final BigInteger[] counts = new BigInteger[Meal.values().length];
    private final Meal[] slots = new Meal[SLOT_COUNT];
    private int strength;
    private int capacity = Meal.MUSHROOM_SOUP.strength;

    public MealState() {
        Arrays.fill(counts, BigInteger.ZERO);
    }

    public int strength() { return strength; }
    public int capacity() { return capacity; }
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
        if (count(meal).signum() <= 0 || carries(meal)) return false;
        for (int index = 0; index < slots.length; index++) {
            if (slots[index] == null) {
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
        if (index >= 0 && index < slots.length) slots[index] = null;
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
        counts[meal.ordinal()] = count(meal).subtract(BigInteger.ONE);
        if (count(meal).signum() == 0) {
            for (int index = 0; index < slots.length; index++) {
                if (slots[index] == meal) remove(index);
            }
        }
        capacity = meal.strength;
        strength = capacity;
        return true;
    }

    public boolean spend(int amount) {
        if (amount <= 0 || strength < amount) return false;
        strength -= amount;
        return true;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("strength", strength);
        tag.putInt("capacity", capacity);
        for (Meal meal : Meal.values()) tag.putString(meal.id, count(meal).toString());
        for (int index = 0; index < slots.length; index++) {
            if (slots[index] != null) tag.putString("slot" + index, slots[index].id);
        }
        return tag;
    }

    public static MealState load(CompoundTag tag) {
        MealState state = new MealState();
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
        return state;
    }
}
