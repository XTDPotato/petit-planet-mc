package xbgd;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

final class CropCompatibility {
    private static final List<TagKey<Item>> SEEDS = SeasonCrop.cultivarIds().stream()
            .map(id -> TagKey.create(Registries.ITEM,
                    ResourceLocation.fromNamespaceAndPath("c", "seeds/" + (id.equals("melon") ? "sweet_melon" : id))))
            .toList();

    static int externalSeedFamily(ItemStack stack) {
        if (stack.isEmpty()) return -1;
        String namespace = BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace();
        if (namespace.equals(Xbgd.ID) || namespace.equals("minecraft")) return -1;
        return seedFamily(stack);
    }

    static int nativeSeedFamily(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem item && item.getBlock() instanceof SeasonCrop crop)
            return crop.family();
        return -1;
    }

    static int seedFamily(ItemStack stack) {
        int nativeFamily = nativeSeedFamily(stack);
        if (nativeFamily >= 0) return nativeFamily;
        int found = -1;
        for (int i = 0; i < SEEDS.size(); i++) {
            if (!stack.is(SEEDS.get(i))) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }
}
