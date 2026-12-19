package xbgd;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

final class CatchQuality {
    static final String KEY = "xbgd_quality";
    static final int GOLD = 4, RADIANT = 5;

    static boolean inspects(int quality, boolean first, boolean ordinaryFirst) {
        return quality >= RADIANT || first && (quality == GOLD || ordinaryFirst);
    }

    static int override(ItemStack stack, int fallback) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(KEY, Tag.TAG_ANY_NUMERIC) ? Math.clamp(tag.getInt(KEY), 0, RADIANT) : fallback;
    }

    static void applyRadiant(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY, RADIANT));
    }
}
