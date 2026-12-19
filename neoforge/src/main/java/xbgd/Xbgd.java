package xbgd;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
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
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredHolder;

import java.util.ArrayList;
import java.util.List;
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
    static final DeferredItem<Item> SHORE_REEF = ITEMS.registerSimpleItem("shore_reef");
    static final DeferredItem<Item> SHORE_REEF_SINGLE = ITEMS.registerSimpleItem("shore_reef_single");
    static final DeferredItem<Item> SHORE_REEF_TRIPLE = ITEMS.registerSimpleItem("shore_reef_triple");
    static final DeferredItem<Item> SHORE_REEF_LOW = ITEMS.registerSimpleItem("shore_reef_low");
    static final DeferredItem<Item> SHORE_REEF_CAP = ITEMS.registerSimpleItem("shore_reef_cap");
    static final DeferredItem<Item> NET = ITEMS.registerSimpleItem("insect_net", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> SHOVEL = ITEMS.registerSimpleItem("planet_shovel", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> LUCA = ITEMS.registerSimpleItem("luca");
    static final DeferredItem<Item> PICK = ITEMS.registerSimpleItem("planet_pick", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> MINED_QUARTZ = ITEMS.registerSimpleItem("quartz_chunk");
    static final DeferredItem<Item> MINED_IRON = ITEMS.registerSimpleItem("iron_chunk");
    static final DeferredItem<Item> GOLDFLUX = ITEMS.registerSimpleItem("goldflux_stone");
    static final DeferredItem<Item> MINED_STONE = ITEMS.registerSimpleItem("stone_chunk");
    static final DeferredItem<Item> METEOR_ORE = ITEMS.registerSimpleItem("meteor_ore", new Item.Properties());
    static final DeferredItem<Item> RECIPE_CARD = ITEMS.registerSimpleItem("recipe_card");
    static final DeferredItem<Item> IDEA_CARD = ITEMS.registerSimpleItem("idea_card");
    static final DeferredItem<Item> FLYING_STAR = ITEMS.registerSimpleItem("flying_star",
            new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC));
    static final DeferredItem<Item> DRIFTING_STAR = ITEMS.registerSimpleItem("drifting_star",
            new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC));
    static final DeferredItem<Item> METEOR_FRAGMENT = ITEMS.registerSimpleItem("meteor_fragment", new Item.Properties());
    static final DeferredHolder<EntityType<?>, EntityType<FlyingMeteor>> METEOR = ENTITIES.register("catchable_meteor",
            () -> EntityType.Builder.<FlyingMeteor>of(FlyingMeteor::new, MobCategory.MISC)
                    .sized(.42f, .42f).clientTrackingRange(8).updateInterval(2).build("xbgd:catchable_meteor"));
    static final DeferredItem<Item> ROD = ITEMS.registerSimpleItem("fishing_rod", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> SOUP = ITEMS.registerSimpleItem("mushroom_soup", new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE));
    static final DeferredItem<Item> MANGO = ITEMS.registerSimpleItem("mango", new Item.Properties().food(
            new net.minecraft.world.food.FoodProperties.Builder().nutrition(1).saturationModifier(0).build()));
    static final DeferredItem<Item> SPECIMEN = ITEMS.registerSimpleItem("shore_crab_specimen", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> SPECIMEN_V2 = ITEMS.registerSimpleItem("shore_crab_specimen_v2", new Item.Properties().stacksTo(1));
    static final DeferredHolder<CreativeModeTab, CreativeModeTab> CREATIVE_TAB = CREATIVE_TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.xbgd.main"))
                    .icon(() -> new ItemStack(TONGS.get()))
                    .displayItems((parameters, output) -> displayCreativeItems(output))
                    .build());
    static final DeferredHolder<EntityType<?>, EntityType<ShoreCrab>> CRAB = ENTITIES.register("shore_crab",
            () -> EntityType.Builder.of(ShoreCrab::new, MobCategory.CREATURE).sized(0.48f, 0.29f)
                    .clientTrackingRange(8).build("xbgd:shore_crab"));
    static final DeferredHolder<EntityType<?>, EntityType<FishSchool>> SCHOOL =
            ENTITIES.register("small_fish_school", () -> EntityType.Builder.<FishSchool>of(FishSchool::new,
                    MobCategory.WATER_AMBIENT).sized(.95f,.38f).clientTrackingRange(8).build("xbgd:small_fish_school"));
    static final DeferredHolder<EntityType<?>, EntityType<SurfaceFish>> MEDIUM_FISH = surfaceFish("medium_fish", .46f, .28f);
    static final DeferredHolder<EntityType<?>, EntityType<SurfaceFish>> LARGE_FISH = surfaceFish("large_fish", .65f, .36f);

    static DeferredHolder<EntityType<?>, EntityType<SurfaceFish>> surfaceFish(String name, float width, float height) {
        return ENTITIES.register(name, () -> EntityType.Builder.of(SurfaceFish::new, MobCategory.WATER_AMBIENT)
                .sized(width, height).clientTrackingRange(8).updateInterval(1).build(id(name).toString()));
    }
    static final DeferredHolder<EntityType<?>, EntityType<ShoreCrab>> CRAB_V2 = ENTITIES.register("shore_crab_v2",
            () -> EntityType.Builder.of(ShoreCrab::new, MobCategory.CREATURE).sized(0.54f, 0.29f)
                    .clientTrackingRange(8).build("xbgd:shore_crab_v2"));
    static final DeferredHolder<EntityType<?>, EntityType<GroundParcel>> PARCEL = ENTITIES.register("ground_parcel",
            () -> EntityType.Builder.<GroundParcel>of(GroundParcel::new, MobCategory.MISC)
                    .sized(0.66f, 0.48f).clientTrackingRange(8).updateInterval(1).build("xbgd:ground_parcel"));

    static final DeferredHolder<EntityType<?>, EntityType<WeedLift>> WEED_LIFT =
            ENTITIES.register("weed_lift", WeedLift::type);

    private static final java.util.List<String> WILD_FRUITS =
            java.util.List.of("apple", "plum", "mango", "avocado", "cactus_fruit");

    private static void displayCreativeItems(CreativeModeTab.Output output) {
        var ordered = new java.util.LinkedHashSet<Item>();
        java.util.Arrays.stream(MealState.Meal.values())
                .sorted(java.util.Comparator.comparingInt((MealState.Meal meal) -> meal.quality).reversed())
                .forEach(meal -> ordered.add(meal.item()));
        for (String fruit : WILD_FRUITS) ordered.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id(fruit)));
        ITEMS.getEntries().forEach(entry -> ordered.add(entry.get()));
        ordered.forEach(output::accept);
    }

    public Xbgd(IEventBus bus) {
        for (var species : java.util.List.of("cod","salmon","pufferfish","tropical_fish"))
            ITEMS.registerSimpleItem("caught_"+species,new Item.Properties());
        AquaticCatalog.register();
        AquaticSpawns.register();
        ShoreSpecies.register();
        for (var meal : MealState.Meal.values()) {
            if (meal == MealState.Meal.MUSHROOM_SOUP) continue;
            var rarity = switch (meal.quality) {
                case 2 -> net.minecraft.world.item.Rarity.RARE;
                case 3, 4 -> net.minecraft.world.item.Rarity.EPIC;
                default -> net.minecraft.world.item.Rarity.COMMON;
            };
            ITEMS.registerSimpleItem(meal.id, new Item.Properties().rarity(rarity));
        }
        for (var fruit : java.util.List.of("apple", "plum", "avocado", "cactus_fruit","tomato")) {
            ITEMS.registerSimpleItem(fruit, new Item.Properties().food(
                    new net.minecraft.world.food.FoodProperties.Builder().nutrition(1).saturationModifier(0).build()));
        }
        OrchardTree.register(bus);
        PlantCatalog.register();
        WeedPatch.register(bus);
        BeachShell.register(bus);
        GrassClump.register(bus);
        ShovelGround.register(bus);
        SeasonCrop.register(bus);
        WildCropFeature.register(bus);
        ReefWorldgen.register(bus);
        SurfaceOre.register(bus);
        MiscItems.register();
        Furniture.register(bus);
        MarketStand.register(bus);
        FarmStation.register(bus);
        Market.register();
        ITEMS.register(bus);
        CREATIVE_TABS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(MealNetwork::register);
        bus.addListener(ShoreSpecies::placements);
        bus.addListener(AquaticSpawns::placements);
        bus.addListener((EntityAttributeCreationEvent event) -> {
            event.put(CRAB.get(), ShoreCrab.attributes().build());
            event.put(SCHOOL.get(), net.minecraft.world.entity.animal.AbstractFish.createAttributes().build());
            event.put(MEDIUM_FISH.get(), net.minecraft.world.entity.animal.AbstractFish.createAttributes().build());
            event.put(LARGE_FISH.get(), net.minecraft.world.entity.animal.AbstractFish.createAttributes().build());
            AquaticSpawns.attributes(event);
            event.put(CRAB_V2.get(), ShoreCrab.attributes().build());
            for (var species : ShoreSpecies.all()) event.put(species.entity.get(), ShoreCrab.attributes().build());
        });
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
                event.accept(TONGS);
                event.accept(NET);
                event.accept(SHOVEL);
                event.accept(PICK);
            }
            if (event.getTabKey().equals(CreativeModeTabs.SPAWN_EGGS)) {
                AquaticSpawns.creative(event);
                ShoreSpecies.creative(event, true);
            }
            if (event.getTabKey().equals(CreativeModeTabs.INGREDIENTS)) ShoreSpecies.creative(event, false);
        });
        NeoForge.EVENT_BUS.addListener(Xbgd::commands);
        NeoForge.EVENT_BUS.addListener(Xbgd::tick);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) -> {
            if (CarpetFurniture.top(event.getLevel(), event.getPos()).getBlock() instanceof FurnitureBlock)
                event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(MeteorSpawns::tick);
        NeoForge.EVENT_BUS.addListener(MoundFalls::tick);
        NeoForge.EVENT_BUS.addListener(CreatureSpawns::tick);
        NeoForge.EVENT_BUS.addListener(ShoreSpecies::riverSpawns);
        NeoForge.EVENT_BUS.addListener(MealBonuses::gift);
        NeoForge.EVENT_BUS.addListener(TreeFelling::onAxeBreak);
        Exhaustion.register();
        ShoreKnockdown.register(bus);
        OrbitStars.register(bus);
        NeoForge.EVENT_BUS.addListener(GroundParcel::convert);
        NeoForge.EVENT_BUS.addListener((ItemEntityPickupEvent.Post event) -> {
            if (event.getPlayer() instanceof ServerPlayer player)
                CatchJournal.publish(player, CatchJournal.pickup(event.getOriginalStack(), event.getCurrentStack()));
        });
        NeoForge.EVENT_BUS.addListener(ReefHabitat::residentRemoved);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                var bag = backpack(player);
                if (bag.sealLegacyStars()) saveBackpack(player, bag);
                MealNetwork.sync(player, state(player));
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone event) -> {
            for (String tag : List.of(Fishing.SEEN, Fishing.SKIP_INSPECT)) {
                event.getEntity().getPersistentData().putBoolean(tag, event.getOriginal().getPersistentData().getBoolean(tag));
            }
            for (String tag : List.of(Fishing.CAUGHT_SPECIES, ShoreInspection.CAUGHT, NetCapture.CAUGHT, CatchJournal.STORAGE)) {
                event.getEntity().getPersistentData().put(tag, event.getOriginal().getPersistentData().getCompound(tag).copy());
            }
            CompoundTag old = event.getOriginal().getPersistentData().getCompound(MEALS);
            event.getEntity().getPersistentData().put(MEALS, old.copy());
            event.getEntity().getPersistentData().put(BACKPACK,
                    event.getOriginal().getPersistentData().getCompound(BACKPACK).copy());
            event.getEntity().getPersistentData().put(Museum.STORAGE,
                    event.getOriginal().getPersistentData().getCompound(Museum.STORAGE).copy());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) MealNetwork.sync(player, state(player));
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) { NetCapture.clear(player); Fishing.clear(player); ShoreCapture.clear(player); ParcelActions.clear(player); BackpackTools.reset(player); Exhaustion.clear(player); }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) { NetCapture.clear(player); Fishing.clear(player); ShoreCapture.clear(player); ParcelActions.clear(player); BackpackTools.reset(player); Exhaustion.clear(player); }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) -> {
            if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer target) {
                MealNetwork.trackTongs(observer, target);
                Showcase.track(observer, target);
                NetCapture.track(observer, target);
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
        commit(player, state, true);
    }

    static void commit(ServerPlayer player, MealState state, boolean animateOnDepletion) {
        if (java.util.stream.IntStream.range(0, MealState.SLOT_COUNT).anyMatch(i -> state.carriedId(i) < -1))
            state.prune(backpack(player));
        int previousStrength = state(player).strength();
        player.getPersistentData().put(MEALS, state.save());
        MealNetwork.sync(player, state);
        if (animateOnDepletion && previousStrength > 0 && state.strength() == 0) Exhaustion.start(player);
    }

    static BackpackStorage backpack(ServerPlayer player) {
        return BackpackStorage.load(player.getPersistentData().getCompound(BACKPACK), player.registryAccess());
    }

    static void saveBackpack(ServerPlayer player, BackpackStorage storage) {
        player.getPersistentData().put(BACKPACK, storage.save(player.registryAccess()));
    }

    static void store(ServerPlayer player, MealState meals, Iterable<ItemStack> stacks) {
        store(player, meals, stacks, false);
    }

    // Inventory transfers and creature inspections have their own timing; only actual pickups announce loot.
    static void pickUp(ServerPlayer player, Iterable<ItemStack> stacks) {
        store(player, state(player), stacks, true);
    }

    static void giveToInventory(ServerPlayer player, ItemStack stack, boolean announce) {
        var remainder = stack.copy();
        player.getInventory().add(remainder);
        if (announce) CatchJournal.publish(player, CatchJournal.pickup(stack, remainder));
        if (!remainder.isEmpty()) player.drop(remainder, false);
    }

    private static void store(ServerPlayer player, MealState meals, Iterable<ItemStack> stacks, boolean announce) {
        BackpackStorage storage = null;
        for (var stack : stacks) {
            if (stack.isEmpty()) continue;
            var meal = MealState.Meal.of(stack);
            if (meal != null) {
                meals.add(meal, stack.getCount());
            } else if (CropCompatibility.nativeSeedFamily(stack) >= 0 || CropFertilizer.of(stack) != CropFertilizer.NONE) {
                giveToInventory(player, stack, announce);
                continue;
            } else if (GroundParcel.belongs(stack)) {
                if (storage == null) storage = backpack(player);
                storage.add(stack);
                if (stack.is(ROD.get())) Fishing.discover(player);
            } else continue;
            if (announce) CatchJournal.publish(player, CatchJournal.pickup(stack, ItemStack.EMPTY));
        }
        if (storage != null) saveBackpack(player, storage);
        commit(player, meals);
    }

    static void handleMeal(ServerPlayer player, MealNetwork.Request request) {
        MealState state = state(player);
        switch (request.action()) {
            case TOGGLE_CARRIED -> {
                int id = request.value();
                int slot = state.carriedSlot(id);
                if (slot >= 0) {
                    state.remove(slot);
                    commit(player, state);
                } else if (id < -1) {
                    var entry = backpack(player).get(id);
                    if (entry != null && storedStrength(entry.stack()) > 0 && state.carryStored(id))
                        commit(player, state);
                } else {
                    var meal = MealState.Meal.fromSlot(id);
                    if (meal != null && state.carry(meal)) commit(player, state);
                }
            }
            case CARRY -> {
                if (request.value() < -1) {
                    var entry = backpack(player).get(request.value());
                    if (entry != null && storedStrength(entry.stack()) > 0 && state.carryStored(entry.slot()))
                        commit(player, state);
                    break;
                }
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
                if (state.firstCarried() < -1) {
                    eatStored(player, state.firstCarried(), false);
                } else if (state.strength() > 5 && state.nextMeal() != null) {
                    MealNetwork.openDialog(player, fullMealDialog(state.nextMeal().slotId()));
                } else {
                    var meal = state.nextMeal();
                    if (state.eat(meal, true)) {
                        commit(player, state);
                        finishMeal(player, meal, state);
                    } else {
                        player.displayClientMessage(Component.translatable(state.strength() > 0
                                ? "message.xbgd.still_full" : "message.xbgd.no_meal"), true);
                    }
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
        finishMeal(player, catalog[mealId], state);
    }

    static void eatBackpackMeal(ServerPlayer player, int slot) {
        var meal = MealState.Meal.fromSlot(slot);
        if (meal == null) {
            eatStored(player, slot, false);
            return;
        }
        MealState state = state(player);
        if (state.count(meal).signum() <= 0) return;
        if (state.strength() > 5) {
            MealNetwork.openDialog(player, fullMealDialog(meal.slotId()));
            return;
        }
        if (!state.eat(meal, true)) return;
        commit(player, state);
        finishMeal(player, meal, state);
    }

    private static void finishMeal(ServerPlayer player, MealState.Meal meal, MealState state) {
        MealBonuses.eat(player, meal);
        if (Showcase.held(player, meal.slotId())) {
            long remaining = state.count(meal).min(java.math.BigInteger.valueOf(Long.MAX_VALUE)).longValue();
            Showcase.updateCount(player, meal.slotId(), remaining);
            Showcase.eat(player, meal.slotId());
            player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK,
                    player.getSoundSource(), 0.65f, 1.05f);
        } else playMealUse(player);
    }

    static void eatHeldItem(ServerPlayer player, int slot, boolean confirmed) {
        if (!Showcase.held(player, slot)) return;
        if (MealState.Meal.fromSlot(slot) != null) {
            eatBackpackMeal(player, slot);
            return;
        }
        eatStored(player, slot, confirmed);
    }

    static int storedStrength(ItemStack stack) {
        if (!Showcase.isEdible(stack)) return 0;
        var custom = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        var food = stack.get(net.minecraft.core.component.DataComponents.FOOD);
        return custom != null && custom.copyTag().contains("xbgd_strength")
                ? custom.copyTag().getInt("xbgd_strength") : Showcase.isCrop(stack) ? 15 : food == null ? 0 : food.nutrition();
    }

    static void eatStored(ServerPlayer player, int slot, boolean confirmed) {
        var storage = backpack(player);
        var entry = storage.get(slot);
        if (entry == null || entry.count() <= 0 || storedStrength(entry.stack()) <= 0) return;
        if (!confirmed && state(player).strength() > 5) {
            MealNetwork.openDialog(player, fullMealDialog(slot));
            return;
        }
        var meals = state(player);
        int strength = storedStrength(entry.stack());
        storage.subtract(entry, 1);
        saveBackpack(player, storage);
        meals.restore(strength);
        commit(player, meals);
        MealBonuses.eat(player, entry.stack());
        if (Showcase.held(player, slot)) {
            Showcase.updateCount(player, slot, storage.get(slot) == null ? 0 : storage.get(slot).count());
            Showcase.eat(player, slot);
        } else player.swing(InteractionHand.MAIN_HAND, true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_EAT,
                player.getSoundSource(), 0.7f, 1.0f);
    }

    private static MealNetwork.Dialog fullMealDialog(int slot) {
        return new MealNetwork.Dialog("似乎还是很饱，\n即便再吃也无法增加力气。", "继续食用", "取消", slot);
    }

    private static void playMealUse(ServerPlayer player) {
        player.swing(InteractionHand.MAIN_HAND, true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK,
                player.getSoundSource(), 0.65f, 1.05f);
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ShoreApproach.sample(player);
        Market.tick(player);
        BackpackTools.tick(player);
        ShoreCapture.tick(player);
        ParcelActions.tick(player);
        DecorationPickup.tick(player);
        ShovelGround.tick(player);
        PickMining.tick(player);
        Showcase.tick(player);
        NetCapture.tick(player);
        Fishing.tick(player);
        if (player.isAlive()) moveInventoryItems(player);
    }

    private static void moveInventoryItems(ServerPlayer player) {
        var inventory = player.getInventory();
        ArrayList<ItemStack> received = null;
        for (int index = 0; index < inventory.getContainerSize(); index++) {
            var stack = inventory.getItem(index);
            if (stack.is(MarketStand.ITEM.get()) || stack.is(FarmStation.MIXER_ITEM.get())
                    || stack.is(FarmStation.SHOP_ITEM.get()) || SurfaceOre.pileItem(stack)) continue;
            if (CropCompatibility.nativeSeedFamily(stack) >= 0 || CropFertilizer.of(stack) != CropFertilizer.NONE) continue;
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
        Museum.commands(event);
        event.getDispatcher().register(Commands.literal("petitplanet_fishing").requires(s -> s.hasPermission(2))
                .then(Commands.literal("debug").then(Commands.argument("players", EntityArgument.players())
                        .then(Commands.argument("enabled", BoolArgumentType.bool()).executes(c -> {
                            boolean enabled = BoolArgumentType.getBool(c, "enabled");
                            var targets = EntityArgument.getPlayers(c, "players");
                            for (var target : targets)
                                DialogChannel.send(target, "cast", "debug_meter", Boolean.toString(enabled));
                            c.getSource().sendSuccess(() -> Component.translatable(enabled
                                    ? "command.xbgd.fishing.debug.enabled"
                                    : "command.xbgd.fishing.debug.disabled", targets.size()), false);
                            return targets.size();
                        }))))
                .then(Commands.literal("inspect").then(Commands.argument("players", EntityArgument.players())
                        .then(Commands.argument("enabled", BoolArgumentType.bool()).executes(c -> {
                            boolean enabled = BoolArgumentType.getBool(c, "enabled");
                            var targets = EntityArgument.getPlayers(c, "players");
                            for (var target : targets) {
                                target.getPersistentData().putBoolean(Fishing.SKIP_INSPECT, !enabled);
                                if (!enabled) Fishing.skipInspection(target);
                            }
                            c.getSource().sendSuccess(() -> Component.translatable(enabled
                                    ? "command.xbgd.fishing.inspect.enabled"
                                    : "command.xbgd.fishing.inspect.disabled", targets.size()), true);
                            return targets.size();
                        })))));
        event.getDispatcher().register(Commands.literal("petitplanet_tutorial").requires(s -> s.hasPermission(2))
                .then(Commands.argument("players", EntityArgument.players()).then(Commands.literal("fishing").executes(c -> {
                    var targets = EntityArgument.getPlayers(c, "players");
                    for (var player : targets) DialogChannel.send(player, "guide", "replay", "");
                    return targets.size();
                }))));
        var strength = Commands.literal("petitplanet_strength").requires(source -> source.hasPermission(2));
        for (String operation : new String[]{"add", "remove", "setmax"}) {
            var amount = Commands.argument("amount", IntegerArgumentType.integer(1))
                    .executes(context -> editStrength(context, operation, false));
            if (operation.equals("setmax")) {
                amount.then(Commands.argument("refill", BoolArgumentType.bool())
                        .executes(context -> editStrength(context, operation, BoolArgumentType.getBool(context, "refill"))));
            }
            strength.then(Commands.literal(operation).then(Commands.argument("players", EntityArgument.players()).then(amount)));
        }
        event.getDispatcher().register(strength);
        var coins = Commands.literal("petitplanet_coin").requires(source -> source.hasPermission(2));
        for (String operation : new String[]{"add", "remove"}) {
            coins.then(Commands.literal(operation)
                    .then(Commands.argument("players", EntityArgument.players())
                    .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                    .executes(context -> {
                        var targets = EntityArgument.getPlayers(context, "players");
                        int amount = IntegerArgumentType.getInteger(context, "amount");
                        int delta = operation.equals("add") ? amount : -amount;
                        int changed = 0;
                        for (var target : targets) {
                            var wallet = state(target);
                            if (!wallet.changeCoins(delta)) {
                                context.getSource().sendFailure(Component.literal(target.getScoreboardName()
                                        + (delta < 0 ? " 的碎钱不足" : " 的碎钱将超过上限")));
                                continue;
                            }
                            commit(target, wallet);
                            context.getSource().sendSuccess(() -> Component.literal(target.getScoreboardName()
                                    + " 的碎钱余额为 " + wallet.coins()), true);
                            changed++;
                        }
                        return changed;
                    }))));
        }
        coins.then(Commands.literal("test").then(Commands.argument("player", EntityArgument.player())
                .executes(context -> {
                    var player = EntityArgument.getPlayer(context, "player");
                    int balance = state(player).coins();
                    context.getSource().sendSuccess(() -> Component.literal(
                            player.getScoreboardName() + " 的碎钱余额为 " + balance), false);
                    return balance;
                })));
        coins.then(Commands.literal("reset").then(Commands.argument("players", EntityArgument.players())
                .executes(context -> {
                    var players = EntityArgument.getPlayers(context, "players");
                    for (var player : players) {
                        var wallet = state(player);
                        wallet.changeCoins(-wallet.coins());
                        commit(player, wallet);
                        context.getSource().sendSuccess(() -> Component.literal(
                                player.getScoreboardName() + " 的碎钱已清零"), true);
                    }
                    return players.size();
                })));
        event.getDispatcher().register(coins);
        DialogChannel.commands(event);
        event.getDispatcher().register(Commands.literal("petitplanet_dialogv1")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("players", EntityArgument.players())
                        .then(Commands.literal("open")
                                .then(Commands.argument("dialog", StringArgumentType.greedyString())
                                        .executes(context -> {
                                            String input = StringArgumentType.getString(context, "dialog");
                                            try {
                                                if (!input.stripLeading().startsWith("{")) {
                                                    Path root = FMLPaths.CONFIGDIR.get().resolve("petitplanet/dialogv1").normalize();
                                                    Path file = root.resolve(input).normalize();
                                                    if (!file.startsWith(root) || !file.toRealPath().startsWith(root.toRealPath()))
                                                        throw new IllegalArgumentException("无效文件路径");
                                                    input = DialogBook.read(file);
                                                }
                                                var object = JsonParser.parseString(input).getAsJsonObject();
                                                if (!object.has("pages") && (object.has("speaker") || object.has("choices") || object.has("reward"))) {
                                                    var single = object.deepCopy();
                                                    single.addProperty("id","start");
                                                    if (!single.has("choices")) single.add("choices",new com.google.gson.JsonArray());
                                                    var pages = new com.google.gson.JsonArray();
                                                    pages.add(single);
                                                    object = new JsonObject();
                                                    object.addProperty("version",1);
                                                    object.add("pages",pages);
                                                    input = object.toString();
                                                }
                                                if (object.has("pages")) {
                                                    DialogBook.parse(input);
                                                    var players = EntityArgument.getPlayers(context,"players");
                                                    for (var p : players) DialogChannel.send(p,"play","",input);
                                                    return players.size();
                                                }
                                            } catch(Exception e) {
                                                context.getSource().sendFailure(Component.literal("无法打开对话 "+e.getMessage()));
                                                return 0;
                                            }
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

    private static int editStrength(CommandContext<CommandSourceStack> context, String operation, boolean refill)
            throws CommandSyntaxException {
        int amount = IntegerArgumentType.getInteger(context, "amount");
        int changed = 0;
        for (var player : EntityArgument.getPlayers(context, "players")) {
            var meals = state(player);
            int before = meals.strength();
            int maximum = meals.capacity();
            if (operation.equals("setmax")) meals.setCapacity(amount, refill);
            else meals.changeStrength(operation.equals("add") ? amount : -amount);
            boolean updated = meals.strength() != before || meals.capacity() != maximum;
            if (updated) {
                commit(player, meals);
                changed++;
            }
            context.getSource().sendSuccess(() -> Component.literal(player.getScoreboardName() + " 的力气为 "
                    + meals.strength() + "/" + meals.capacity() + (updated ? "" : "（未变更）")), updated);
        }
        return changed;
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
