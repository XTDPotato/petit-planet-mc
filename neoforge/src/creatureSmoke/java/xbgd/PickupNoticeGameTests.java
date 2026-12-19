package xbgd;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class PickupNoticeGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void pickupFeedKeepsActualCountAndQuality(GameTestHelper helper) {
        var stack = new ItemStack(Items.APPLE, 8);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("海边的苹果"));
        helper.assertTrue(CatchJournal.pickup(stack, stack.copy()) == null, "未入包的物品不应出现拾取提示");
        var received = CatchJournal.pickup(stack, stack.copyWithCount(5));
        helper.assertTrue(received.kind() == CatchJournal.Kind.CAUGHT && received.stars() == 0
                && received.stack().getCount() == 3 && ItemStack.isSameItemSameComponents(stack, received.stack()),
                "部分拾取必须保留名称并只计入背包实际增加的数量");
        var feed = new PickupFeed();
        feed.add(received, 0);
        feed.add(CatchJournal.pickup(stack, ItemStack.EMPTY), 1);
        CatchQuality.applyRadiant(stack);
        feed.add(CatchJournal.pickup(stack, ItemStack.EMPTY), 2);
        feed.add(CatchJournal.pickup(new ItemStack(Xbgd.MINED_IRON.get()), ItemStack.EMPTY), 3);
        var visible = feed.visible(5000, 2);
        helper.assertTrue(visible.size() == 2 && visible.getFirst().notice().stack().getCount() == 11
                && received.stack().getCount() == 3 && stack.getCount() == 8
                && CatchQuality.override(visible.getFirst().notice().stack(), 0) == 0
                && CatchQuality.override(visible.getLast().notice().stack(), 0) == CatchQuality.RADIANT,
                "同一物品只显示一行，不可合并不同品质或改写原始物品");
        visible = feed.visible(5000 + PickupFeed.DISPLAY_MS, 2);
        helper.assertTrue(visible.size() == 1 && visible.getFirst().notice().stack().is(Xbgd.MINED_IRON.get()),
                "排队中的矿物提示应从实际出现时开始计时");
        feed.clear();
        helper.assertTrue(feed.visible(9000, 2).isEmpty(), "退出后不应残留拾取提示");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void parcelPickupDoesNotRecordAnotherCatch(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            var journal = player.getPersistentData().getCompound(CatchJournal.STORAGE).copy();
            var sample = new ItemStack(Xbgd.SPECIMEN.get());
            var seed = SeasonCrop.seeds(0);
            long before = count(player, sample);
            Xbgd.pickUp(player, List.of(sample, seed, ItemStack.EMPTY));
            helper.assertTrue(count(player, sample) == before + 1 && player.getInventory().contains(seed)
                    && journal.equals(player.getPersistentData().getCompound(CatchJournal.STORAGE)),
                    "拾取包裹应正确分发种子和标本，不应重复结算捕获");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static long count(net.minecraft.server.level.ServerPlayer player, ItemStack sample) {
        long count = 0;
        for (var entry : Xbgd.backpack(player).entries())
            if (ItemStack.isSameItemSameComponents(entry.stack(), sample)) count += entry.count();
        return count;
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void pouchTogglesMealsAndStoredFoodWithoutRemovingStock(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            var soup = MealState.Meal.MUSHROOM_SOUP;
            var fruit = new ItemStack(Xbgd.MANGO.get());
            Xbgd.store(player, Xbgd.state(player), List.of(new ItemStack(soup.item()), fruit));
            int fruitId = Xbgd.backpack(player).entries().iterator().next().slot();
            var action = MealNetwork.Action.TOGGLE_CARRIED;
            Xbgd.handleMeal(player, new MealNetwork.Request(action, soup.slotId()));
            Xbgd.handleMeal(player, new MealNetwork.Request(action, fruitId));
            helper.assertTrue(Xbgd.state(player).carriedId(0) == soup.slotId()
                    && Xbgd.state(player).carriedId(1) == fruitId, "Pouch did not carry both selected foods");
            Xbgd.handleMeal(player, new MealNetwork.Request(action, soup.slotId()));
            helper.assertTrue(!Xbgd.state(player).carriesId(soup.slotId())
                    && Xbgd.state(player).carriesId(fruitId), "Toggle canceled the wrong item");
            Xbgd.handleMeal(player, new MealNetwork.Request(action, fruitId));
            helper.assertTrue(Xbgd.state(player).firstCarried() == 0
                    && Xbgd.state(player).count(soup).intValueExact() == 1 && count(player, fruit) == 1,
                    "Toggling carry consumed food");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }
}
