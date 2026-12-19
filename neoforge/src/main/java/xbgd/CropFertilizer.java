package xbgd;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredItem;

enum CropFertilizer implements StringRepresentable {
    NONE("false", null),
    ROOT("true", "quick_root_fertilizer"),
    QUALITY("quality", "quality_fertilizer"),
    YIELD("yield", "yield_fertilizer");

    private final String stateName;
    private final DeferredItem<Item> item;

    CropFertilizer(String stateName, String itemId) {
        this.stateName = stateName;
        item = itemId == null ? null : Xbgd.ITEMS.registerSimpleItem(itemId);
    }

    @Override
    public String getSerializedName() {
        return stateName;
    }

    ItemStack stack(int count) { return new ItemStack(item.get(), count); }

    static CropFertilizer of(ItemStack stack) {
        if (stack.is(ROOT.item.get())) return ROOT;
        if (stack.is(QUALITY.item.get())) return QUALITY;
        if (stack.is(YIELD.item.get())) return YIELD;
        return NONE;
    }

    boolean replacesWater() {
        return this == QUALITY || this == YIELD;
    }

    int qualityPoints(int days, boolean watered) {
        return (watered || replacesWater() ? days * 1000 : 0) + (this == QUALITY ? 100 : 0);
    }

    int yieldPoints(int days, boolean watered) {
        return (watered || replacesWater() ? days * 50 : 0) + (this == YIELD ? 60 : 0);
    }
}
