package xbgd;

import net.minecraft.core.component.DataComponents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

final class CatchSizes {
    static int tier(int min, int max, int index) {
        if (min <= 0 || max < min) return 0;
        return min + (int) ((long) (max - min) * index / 2);
    }

    static int roll(int min, int max, RandomSource random) {
        return tier(min, max, random.nextInt(3));
    }

    static int nearestTier(int min, int max, int size) {
        int middle = tier(min, max, 1);
        if (middle == 0) return 0;
        if (2L * size <= (long) min + middle) return min;
        if (2L * size >= (long) middle + max) return max;
        return middle;
    }

    static int size(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("size");
    }

    static ItemStack stackIdentity(ItemStack stack) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!data.hasUUID("specimen")) return stack;
        data.remove("specimen");
        var result = stack.copy();
        if (data.isEmpty()) result.remove(DataComponents.CUSTOM_DATA);
        else result.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return result;
    }
}
