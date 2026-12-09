package xbgd;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredHolder;

import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;

@Mod(Xbgd.ID)
public final class Xbgd {
    public static final String ID = "xbgd";
    private static final String MEALS = "xbgd_meals";
    static final String BACKPACK = "xbgd_backpack";
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);
    static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    static final DeferredItem<Item> TONGS = ITEMS.registerSimpleItem("sea_tongs", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> SOUP = ITEMS.registerSimpleItem("mushroom_soup", new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE));
    static final DeferredItem<Item> MANGO = ITEMS.registerSimpleItem("mango", new Item.Properties().food(
            new net.minecraft.world.food.FoodProperties.Builder().nutrition(1).saturationModifier(0).build()));
    static final DeferredItem<Item> SPECIMEN = ITEMS.registerSimpleItem("shore_crab_specimen", new Item.Properties().stacksTo(1));
    static final DeferredHolder<CreativeModeTab, CreativeModeTab> CREATIVE_TAB = CREATIVE_TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.xbgd.main"))
                    .icon(() -> new ItemStack(TONGS.get()))
                    .displayItems((parameters, output) -> ITEMS.getEntries().forEach(item -> output.accept(item.get())))
                    .build());
    static final DeferredHolder<EntityType<?>, EntityType<ShoreCrab>> CRAB = ENTITIES.register("shore_crab",
            () -> EntityType.Builder.of(ShoreCrab::new, MobCategory.CREATURE).sized(0.48f, 0.29f)
                    .clientTrackingRange(8).build("xbgd:shore_crab"));
    static final DeferredHolder<EntityType<?>, EntityType<GroundParcel>> PARCEL = ENTITIES.register("ground_parcel",
            () -> EntityType.Builder.<GroundParcel>of(GroundParcel::new, MobCategory.MISC)
                    .sized(0.66f, 0.48f).clientTrackingRange(8).updateInterval(1).build("xbgd:ground_parcel"));

    public Xbgd(IEventBus bus) {
        for (var meal : MealState.Meal.values()) {
            if (meal == MealState.Meal.MUSHROOM_SOUP) continue;
            var rarity = switch (meal.quality) {
                case 2 -> net.minecraft.world.item.Rarity.RARE;
                case 3, 4 -> net.minecraft.world.item.Rarity.EPIC;
                default -> net.minecraft.world.item.Rarity.COMMON;
            };
            ITEMS.registerSimpleItem(meal.id, new Item.Properties().rarity(rarity));
        }
        for (var fruit : java.util.List.of("apple", "plum", "avocado", "cactus_fruit")) {
            ITEMS.registerSimpleItem(fruit, new Item.Properties().food(
                    new net.minecraft.world.food.FoodProperties.Builder().nutrition(1).saturationModifier(0).build()));
        }
        ITEMS.register(bus);
        CREATIVE_TABS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(MealNetwork::register);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(CRAB.get(), ShoreCrab.attributes().build()));
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) event.accept(TONGS);
        });
        NeoForge.EVENT_BUS.addListener(Xbgd::commands);
        NeoForge.EVENT_BUS.addListener(Xbgd::tick);
        Exhaustion.register();
        NeoForge.EVENT_BUS.addListener(GroundParcel::convert);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) MealNetwork.sync(player, state(player));
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone event) -> {
            CompoundTag old = event.getOriginal().getPersistentData().getCompound(MEALS);
            event.getEntity().getPersistentData().put(MEALS, old.copy());
            event.getEntity().getPersistentData().put(BACKPACK,
                    event.getOriginal().getPersistentData().getCompound(BACKPACK).copy());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) MealNetwork.sync(player, state(player));
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) { ShoreCapture.clear(player); ParcelActions.clear(player); Showcase.stop(player); BackpackTools.clear(player); Exhaustion.clear(player); }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) { ShoreCapture.clear(player); ParcelActions.clear(player); Showcase.stop(player); BackpackTools.clear(player); Exhaustion.clear(player); }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) -> {
            if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer target) {
                MealNetwork.trackTongs(observer, target);
                Showcase.track(observer, target);
                if (Exhaustion.active(target)) {
                    MealNetwork.trackExhaustion(observer, target, Exhaustion.startTick(target));
                }
            }
        });
    }

    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }

    static MealState state(ServerPlayer player) {
        return MealState.load(player.getPersistentData().getCompound(MEALS));
    }

    static void commit(ServerPlayer player, MealState state) {
        int previousStrength = state(player).strength();
        player.getPersistentData().put(MEALS, state.save());
        MealNetwork.sync(player, state);
        if (previousStrength > 0 && state.strength() == 0) Exhaustion.start(player);
    }

    static BackpackStorage backpack(ServerPlayer player) {
        return BackpackStorage.load(player.getPersistentData().getCompound(BACKPACK), player.registryAccess());
    }

    static void saveBackpack(ServerPlayer player, BackpackStorage storage) {
        player.getPersistentData().put(BACKPACK, storage.save(player.registryAccess()));
    }

    static void store(ServerPlayer player, MealState meals, Iterable<ItemStack> stacks) {
        BackpackStorage storage = null;
        for (var stack : stacks) {
            var meal = MealState.Meal.of(stack);
            if (meal != null) {
                meals.add(meal, stack.getCount());
            } else if (GroundParcel.belongs(stack)) {
                if (storage == null) storage = backpack(player);
                storage.add(stack);
            }
        }
        if (storage != null) saveBackpack(player, storage);
        commit(player, meals);
    }

    static void handleMeal(ServerPlayer player, MealNetwork.Request request) {
        MealState state = state(player);
        switch (request.action()) {
            case CARRY -> {
                var meals = MealState.Meal.values();
                if (request.value() >= 0 && request.value() < meals.length && state.carry(meals[request.value()])) {
                    commit(player, state);
                }
            }
            case REMOVE -> {
                state.remove(request.value());
                commit(player, state);
            }
            case EAT -> {
                if (state.strength() > 5 && state.nextMeal() != null) {
                    MealNetwork.openDialog(player, fullMealDialog(state.nextMeal()));
                } else if (state.eat(state.nextMeal(), true)) {
                    commit(player, state);
                    playMealUse(player);
                } else {
                    player.displayClientMessage(Component.translatable(state.strength() > 0
                            ? "message.xbgd.still_full" : "message.xbgd.no_meal"), true);
                }
            }
            default -> { }
        }
    }

    static void confirmFullMeal(ServerPlayer player, int mealId) {
        var catalog = MealState.Meal.values();
        if (mealId < 0 || mealId >= catalog.length) return;
        MealState state = state(player);
        if (!state.eat(catalog[mealId], true)) return;
        commit(player, state);
        playMealUse(player);
    }

    static void eatBackpackMeal(ServerPlayer player, int slot) {
        var meal = MealState.Meal.fromSlot(slot);
        if (meal == null) return;
        MealState state = state(player);
        if (state.count(meal).signum() <= 0) return;
        if (state.strength() > 5) {
            MealNetwork.openDialog(player, fullMealDialog(meal));
            return;
        }
        if (!state.eat(meal, true)) return;
        commit(player, state);
        playMealUse(player);
    }

    static void eatHeldItem(ServerPlayer player, int slot, boolean confirmed) {
        if (!Showcase.held(player, slot)) return;
        var storage = backpack(player);
        var entry = storage.get(slot);
        if (entry == null || entry.count() <= 0 || !Showcase.isCrop(entry.stack())) return;
        if (!confirmed && state(player).strength() > 5) {
            MealNetwork.openDialog(player, new MealNetwork.Dialog(
                    "现在似乎还不是很饿，需要食用这个食物吗？", "继续食用", "取消", slot));
            return;
        }
        var meals = state(player);
        var food = entry.stack().get(net.minecraft.core.component.DataComponents.FOOD);
        var custom = entry.stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        int strength = custom != null && custom.copyTag().contains("xbgd_strength")
                ? custom.copyTag().getInt("xbgd_strength") : food == null ? 0 : food.nutrition();
        storage.subtract(entry, 1);
        saveBackpack(player, storage);
        meals.restore(strength);
        commit(player, meals);
        Showcase.updateCount(player, slot, storage.get(slot) == null ? 0 : storage.get(slot).count());
        Showcase.eat(player, slot);
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_EAT,
                player.getSoundSource(), 0.7f, 1.0f);
    }

    private static MealNetwork.Dialog fullMealDialog(MealState.Meal meal) {
        return new MealNetwork.Dialog("现在似乎还不是很饿，需要吃饭吗？", "继续食用", "取消", meal.slotId());
    }

    private static void playMealUse(ServerPlayer player) {
        player.swing(InteractionHand.MAIN_HAND, true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK,
                player.getSoundSource(), 0.65f, 1.05f);
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ShoreApproach.sample(player);
        BackpackTools.tick(player);
        ShoreCapture.tick(player);
        ParcelActions.tick(player);
        Showcase.tick(player);
        if (player.isAlive()) moveInventoryItems(player);
    }

    private static void moveInventoryItems(ServerPlayer player) {
        var inventory = player.getInventory();
        ArrayList<ItemStack> received = null;
        for (int index = 0; index < inventory.getContainerSize(); index++) {
            var stack = inventory.getItem(index);
            if (!GroundParcel.belongs(stack)) continue;
            if (received == null) received = new ArrayList<>();
            received.add(stack);
            inventory.setItem(index, ItemStack.EMPTY);
            ParcelActions.syncSlot(player, index);
        }
        if (received != null) {
            store(player, state(player), received);
            player.containerMenu.broadcastChanges();
        }
    }

    private static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("xbgd").requires(source -> source.hasPermission(2))
                .then(Commands.literal("give_soup").then(Commands.argument("count", IntegerArgumentType.integer(1))
                        .executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            int count = IntegerArgumentType.getInteger(context, "count");
                            var state = state(player);
                            state.add(MealState.Meal.MUSHROOM_SOUP, count);
                            commit(player, state);
                            context.getSource().sendSuccess(() -> Component.translatable("message.xbgd.soup_stored", count), false);
                            return 1;
                        }))));
        event.getDispatcher().register(Commands.literal("petitplanet_dialogv1")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("players", EntityArgument.players())
                        .then(Commands.literal("open")
                                .then(Commands.argument("dialog", StringArgumentType.greedyString())
                                        .executes(context -> {
                                            String input = StringArgumentType.getString(context, "dialog");
                                            MealNetwork.Dialog dialog = parseDialog(input);
                                            if (dialog == null) {
                                                context.getSource().sendFailure(Component.literal("对话框参数无效，需提供 JSON 或 dialogv1 下的 JSON 文件名"));
                                                return 0;
                                            }
                                            var targets = EntityArgument.getPlayers(context, "players");
                                            for (var target : targets) MealNetwork.openDialog(target, dialog);
                                            return targets.size();
                                        })))));
    }

    private static MealNetwork.Dialog parseDialog(String input) {
        try {
            String json;
            if (input.stripLeading().startsWith("{")) {
                json = input;
            } else {
                Path root = FMLPaths.CONFIGDIR.get().resolve("petitplanet").resolve("dialogv1").normalize();
                Path file = root.resolve(input).normalize();
                if (!file.startsWith(root) || !Files.isRegularFile(file)) return null;
                json = Files.readString(file);
            }
            JsonObject object = JsonParser.parseString(json).getAsJsonObject();
            String text = object.has("text") ? object.get("text").getAsString() : "";
            String accept = object.has("accept") ? object.get("accept").getAsString() : "继续";
            String cancel = object.has("cancel") ? object.get("cancel").getAsString() : "取消";
            boolean eatSoup = object.has("eatSoup") && object.get("eatSoup").getAsBoolean();
            if (text.isBlank()) return null;
            return new MealNetwork.Dialog(text, accept, cancel, eatSoup);
        } catch (Exception ignored) {
            return null;
        }
    }
}
