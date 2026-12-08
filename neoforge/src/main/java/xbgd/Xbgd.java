package xbgd;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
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

@Mod(Xbgd.ID)
public final class Xbgd {
    public static final String ID = "xbgd";
    private static final String MEALS = "xbgd_meals";
    static final String BACKPACK = "xbgd_backpack";
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);
    static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    static final DeferredItem<Item> TONGS = ITEMS.registerSimpleItem("sea_tongs", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> SOUP = ITEMS.registerSimpleItem("mushroom_soup");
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
            if (event.getEntity() instanceof ServerPlayer player) { ShoreCapture.clear(player); ParcelActions.clear(player); Showcase.stop(player); BackpackTools.clear(player); }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) { ShoreCapture.clear(player); ParcelActions.clear(player); Showcase.stop(player); BackpackTools.clear(player); }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) -> {
            if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer target) {
                MealNetwork.trackTongs(observer, target);
                Showcase.track(observer, target);
            }
        });
    }

    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }

    static MealState state(ServerPlayer player) {
        return MealState.load(player.getPersistentData().getCompound(MEALS));
    }

    static void commit(ServerPlayer player, MealState state) {
        player.getPersistentData().put(MEALS, state.save());
        MealNetwork.sync(player, state);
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
            if (stack.is(SOUP.get())) {
                meals.add(MealState.Meal.MUSHROOM_SOUP, stack.getCount());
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
                if (state.eat()) {
                    commit(player, state);
                    player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK,
                            player.getSoundSource(), 0.65f, 1.05f);
                } else {
                    player.displayClientMessage(Component.translatable(state.strength() > 0
                            ? "message.xbgd.still_full" : "message.xbgd.no_meal"), true);
                }
            }
            default -> { }
        }
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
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
    }
}
