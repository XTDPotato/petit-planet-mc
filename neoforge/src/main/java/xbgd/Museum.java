package xbgd;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.Set;

final class Museum {
    static final String STORAGE = "xbgd_museum";
    static final String DONATED = "xbgd_museum_donated";

    enum Habitat {
        AQUATIC("aquatic"), LAND("land"), SHORE("shore");

        final String key;
        final TagKey<Item> tag;

        Habitat(String key) {
            this.key = key;
            this.tag = TagKey.create(Registries.ITEM, Xbgd.id("backpack/beasts/" + key));
        }
    }

    enum Donation { ADDED, ALREADY_DONATED, MISSING, NOT_SPECIMEN }

    static Habitat habitat(ItemStack stack) {
        if (AquaticCatalog.of(stack) != null) return Habitat.AQUATIC;
        var species = ShoreSpecies.of(stack);
        if (species != null) return species.land() ? Habitat.LAND : Habitat.SHORE;
        if (ShoreCrab.isSpecimen(stack)) return Habitat.SHORE;
        for (var habitat : Habitat.values()) if (stack.is(habitat.tag)) return habitat;
        return null;
    }

    static String species(ItemStack stack) {
        if (ShoreCrab.isSpecimen(stack)) return Xbgd.id("shore_crab_specimen").toString();
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static BackpackStorage collection(ServerPlayer player, Habitat habitat) {
        return BackpackStorage.load(player.getPersistentData().getCompound(STORAGE).getCompound(habitat.key),
                player.registryAccess());
    }

    static ListTag donated(ServerPlayer player) {
        var result = new ListTag();
        for (var habitat : Habitat.values())
            for (var entry : collection(player, habitat).entries())
                result.add(StringTag.valueOf(species(entry.stack())));
        return result;
    }

    static Donation donate(ServerPlayer player, ItemStack specimen) {
        var habitat = habitat(specimen);
        if (habitat == null) return Donation.NOT_SPECIMEN;
        String species = species(specimen);
        var collected = collection(player, habitat);
        for (var entry : collected.entries())
            if (species(entry.stack()).equals(species)) return Donation.ALREADY_DONATED;
        var bag = Xbgd.backpack(player);
        for (var entry : bag.entries()) {
            if (!entry.stack().is(specimen.getItem())) continue;
            collected.add(entry.stack().copyWithCount(1));
            bag.subtract(entry, 1);
            var museum = player.getPersistentData().getCompound(STORAGE);
            museum.put(habitat.key, collected.save(player.registryAccess()));
            player.getPersistentData().put(STORAGE, museum);
            Xbgd.saveBackpack(player, bag);
            if (entry.count() == 1 && Showcase.held(player, entry.slot())) Showcase.stop(player);
            else Showcase.updateCount(player, entry.slot(), entry.count() - 1);
            Xbgd.commit(player, Xbgd.state(player));
            return Donation.ADDED;
        }
        return Donation.MISSING;
    }

    static void clear(ServerPlayer player, Set<Habitat> habitats, boolean museum) {
        if (museum) {
            var collected = player.getPersistentData().getCompound(STORAGE);
            for (var habitat : habitats) collected.remove(habitat.key);
            player.getPersistentData().put(STORAGE, collected);
        } else {
            var bag = Xbgd.backpack(player);
            var entries = new ArrayList<BackpackStorage.Entry>();
            bag.entries().forEach(entries::add);
            for (var entry : entries) {
                var habitat = habitat(entry.stack());
                if (habitat == null || !habitats.contains(habitat)) continue;
                bag.remove(entry);
                if (Showcase.held(player, entry.slot())) Showcase.stop(player);
            }
            Xbgd.saveBackpack(player, bag);
            var state = Xbgd.state(player);
            state.prune(bag);
            Xbgd.commit(player, state);
            return;
        }
        MealNetwork.sync(player, Xbgd.state(player));
    }

    static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("petitplanet_museum").requires(source -> source.hasPermission(2));
        root.then(Commands.literal("donate").then(Commands.argument("player", EntityArgument.player())
                .then(Commands.argument("item", ItemArgument.item(event.getBuildContext()))
                        .executes(ctx -> {
                            var target = EntityArgument.getPlayer(ctx, "player");
                            var item = new ItemStack(ItemArgument.getItem(ctx, "item").getItem());
                            var result = donate(target, item);
                            var text = Component.translatable("command.xbgd.museum." + switch (result) {
                                case ADDED -> "added";
                                case ALREADY_DONATED -> "already";
                                case MISSING -> "missing";
                                case NOT_SPECIMEN -> "invalid";
                            }, target.getDisplayName(), item.getHoverName());
                            if (result == Donation.ADDED) ctx.getSource().sendSuccess(() -> text, true);
                            else ctx.getSource().sendFailure(text);
                            return result == Donation.ADDED ? 1 : 0;
                        }))));
        var clear = Commands.literal("clear");
        for (String storage : new String[]{"backpack", "museum"}) {
            boolean museum = storage.equals("museum");
            var target = Commands.argument("player", EntityArgument.player());
            for (var habitat : Habitat.values())
                target.then(clearScope(habitat.key, Set.of(habitat), museum));
            target.then(clearScope("all", Set.of(Habitat.values()), museum));
            clear.then(Commands.literal(storage).then(target));
        }
        event.getDispatcher().register(root.then(clear));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> clearScope(
            String key, Set<Habitat> habitats, boolean museum) {
        return Commands.literal(key).executes(ctx -> {
            var player = EntityArgument.getPlayer(ctx, "player");
            clear(player, habitats, museum);
            ctx.getSource().sendSuccess(() -> Component.translatable(museum
                    ? "command.xbgd.museum.clear_collection" : "command.xbgd.museum.clear_backpack",
                    player.getDisplayName(), Component.translatable("command.xbgd.museum.scope." + key)), true);
            return 1;
        });
    }
}
