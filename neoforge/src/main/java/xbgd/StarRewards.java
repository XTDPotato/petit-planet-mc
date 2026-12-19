package xbgd;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;

final class StarRewards {
    static final List<String> FURNITURE = Furniture.ids();
    private static final List<String> WOOD = List.of(
            "log", "fir_wood", "frost_pine_wood", "ginkgo_wood", "dragon_wood", "tropical_wood", "baobab_wood");
    private static final MealState.Meal[] MEALS = MealState.Meal.values();
    private static final String[] DESIGNS;
    static {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                StarRewards.class.getResourceAsStream("/xbgd-idea-cards.json")), StandardCharsets.UTF_8)) {
            DESIGNS = new Gson().fromJson(reader, String[].class);
        } catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
    }

    static boolean isStar(ItemStack stack) {
        return stack.is(Xbgd.FLYING_STAR.get()) || stack.is(Xbgd.DRIFTING_STAR.get());
    }

    static boolean furniture(ItemStack stack) {
        return Furniture.get(stack) != null;
    }

    static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id(id)));
    }

    static ItemStack card(String kind, String target) {
        var stack = item(kind);
        var data = new CompoundTag();
        data.putString("star_card", target);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        // Plain text translation arguments deserialize as strings. Keep their form stable across saves.
        Object title = kind.equals("recipe_card") ? item(target).getHoverName() : target;
        stack.set(DataComponents.ITEM_NAME, Component.translatable("item.xbgd." + kind + ".title", title));
        return stack;
    }

    static String target(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("star_card");
    }

    static ItemStack ideaCard(RandomSource random) {
        return card("idea_card", DESIGNS[random.nextInt(DESIGNS.length)]);
    }

    // Independent draws, including already owned cards and recipes.
    static ItemStack draw(boolean drifting, RandomSource random) {
        int roll = random.nextInt(100);
        if (drifting) {
            if (roll < 50) return item(FURNITURE.get(random.nextInt(FURNITURE.size())));
            if (roll < 80) return new ItemStack(MEALS[random.nextInt(MEALS.length)].item());
            if (roll < 86) return item("pebbles");
        } else {
            if (roll < 40) return ideaCard(random);
            if (roll < 80) return card("recipe_card", MEALS[random.nextInt(MEALS.length)].id);
        }
        return item(random.nextBoolean() ? "wood_chips" : WOOD.get(random.nextInt(WOOD.size())));
    }

    private static final RandomSource REWARDS = RandomSource.create();

    static ItemStack seal(ItemStack source) {
        var star = source.copyWithCount(1);
        if (contents(star).isEmpty()) {
            var reward = draw(star.is(Xbgd.DRIFTING_STAR.get()), REWARDS);
            star.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(reward)));
        }
        return star;
    }

    static ItemStack contents(ItemStack star) {
        if (!isStar(star)) return ItemStack.EMPTY;
        return star.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).copyOne();
    }

    // Slot zero is reserved for unclaimed letters already paid for in older saves.
    static ItemStack preview(BackpackStorage bag, int slot) {
        if (slot == 0) return bag.letter;
        var entry = bag.get(slot);
        return entry == null ? ItemStack.EMPTY : contents(entry.stack());
    }

    static void claim(ServerPlayer player, int slot) {
        var bag = Xbgd.backpack(player);
        var reward = preview(bag, slot);
        if (!GroundParcel.belongs(reward) || isStar(reward) || reward.getCount()!=1) return;
        if (slot == 0) bag.letter = ItemStack.EMPTY;
        else bag.subtract(bag.get(slot), 1);
        Xbgd.saveBackpack(player, bag);
        Xbgd.pickUp(player, List.of(reward));
        player.playNotifySound(net.minecraft.sounds.SoundEvents.EXPERIENCE_ORB_PICKUP,
                net.minecraft.sounds.SoundSource.PLAYERS, .65f, 1.4f);
    }
}
