package xbgd;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import static org.lwjgl.glfw.GLFW.*;

@EventBusSubscriber(modid = Xbgd.ID, value = Dist.CLIENT)
public final class DecorationPickupSmoke {
    private static int stage, ticks;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (++ticks > 1800) throw new IllegalStateException("Decoration pickup timed out at " + stage);
        switch (stage) {
            case 0 -> {
                if (mc.screen != null && mc.getOverlay() == null) {
                    LogUtils.getLogger().info("Decoration smoke opening test world from {}", mc.screen.getClass().getName());
                    CreateWorldScreen.openFresh(mc, mc.screen);
                    advanceStage();
                }
            }
            case 1 -> {
                if (mc.screen instanceof CreateWorldScreen screen) {
                    screen.getUiState().setName("Decoration Pickup");
                    screen.getUiState().setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                    var create = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                            .filter(button -> button.getMessage().getContents() instanceof
                                    net.minecraft.network.chat.contents.TranslatableContents text
                                    && text.getKey().equals("selectWorld.create")).findFirst();
                    if (create.isPresent()) {
                        create.get().onPress();
                        advanceStage();
                    }
                }
            }
            case 2 -> {
                if (mc.player != null && mc.screen == null && ticks > 20) {
                    mc.options.pauseOnLostFocus = false;
                    command(mc, "gamerule sendCommandFeedback false");
                    command(mc, "time set noon");
                    var server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    server.execute(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        var level = player.serverLevel();
                        level.getChunk(0,0);
                        for (int x=3; x<=7; x++) for (int z=2; z<=8; z++)
                            level.setBlockAndUpdate(new net.minecraft.core.BlockPos(x,219,z),
                                    net.minecraft.world.level.block.Blocks.SANDSTONE.defaultBlockState());
                        player.connection.teleport(5.5,220,3.5,0,37);
                        GroundParcel.decorate(player, Xbgd.MANGO.get().getDefaultInstance(),
                                new net.minecraft.world.phys.Vec3(5.5,220,5.5),0);
                    });
                    command(mc, "item replace entity @s weapon.offhand with minecraft:stick");
                    advanceStage();
                }
            }
            case 3 -> decorationPickup(mc);
        }
    }

    private static void advanceStage() {
        stage++;
        ticks = 0;
    }

    private static void command(Minecraft mc, String command) {
        mc.player.connection.sendCommand(command);
    }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }

    private static void decorationPickup(Minecraft mc) {
        var pos = new net.minecraft.core.BlockPos(5, 220, 5);
        if (ticks == 40 || ticks == 70 || ticks == 90) {
            var target = DecorationPickup.target(mc.player);
            if (target == null || target.entity() == 0 || !target.pos().equals(pos)
                    || DecorationPickup.emptyHands(mc.player) != (ticks != 40))
                throw new IllegalStateException("Decoration or hand state incorrect at " + ticks + ": " + target);
            attackKey(mc, true);
        }
        if (ticks == 48) screenshot(mc, "decoration-offhand.png");
        if (ticks == 60) {
            attackKey(mc, false);
            command(mc, "item replace entity @s weapon.offhand with minecraft:air");
        }
        if (ticks == 75) attackKey(mc, false);
        if (ticks == 98) screenshot(mc, "decoration-hold.png");
        if (ticks == 112) {
            attackKey(mc, false);
            if (!ClientPlacement.active() || DecorationPickup.target(mc.player) == null)
                throw new IllegalStateException("Left hold did not start a non-destructive move");
            ClientParcels.pickupKey(GLFW_KEY_ESCAPE, GLFW_PRESS);
        }
        if (ticks == 119) {
            if (ClientPlacement.active() || DecorationPickup.target(mc.player) == null)
                throw new IllegalStateException("Esc lost the decoration");
            attackKey(mc, true);
        }
        if (ticks == 141) {
            attackKey(mc,false);
            // Aim at a boundary between two placement cells and collect without moving the crosshair.
            command(mc,"tp @s 4.5 220 3.5 0 37");
        }
        if (ticks == 151) {
            if (!ClientPlacement.active() || !ClientPlacement.target().valid())
                throw new IllegalStateException("Missing move preview");
            screenshot(mc,"decoration-move.png");
            ClientParcels.pickupKey(GLFW_KEY_Q,GLFW_PRESS);
            f(true);
            f(false);
        }
        if (ticks == 166) {
            var target = DecorationPickup.target(mc.player);
            if (ClientPlacement.active() || target == null || target.entity() == 0 || target.pos().getX()!=4)
                throw new IllegalStateException("Mango did not move: "+target+" player="+mc.player.position()
                        +" parcels="+mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(6))
                        .stream().map(p -> p.position().toString()).toList());
            f(true);
        }
        if (ticks == 173) screenshot(mc,"decoration-store.png");
        if (ticks == 185) f(false);
        if (ticks == 200) {
            long mangoes = 0;
            for (var entry : MealNetwork.clientBackpack.entries())
                if (entry.stack().is(Xbgd.MANGO.get())) mangoes += entry.count();
            if (mangoes != 1 || DecorationPickup.target(mc.player) != null
                    || !mc.level.getBlockState(pos.below()).is(net.minecraft.world.level.block.Blocks.SANDSTONE))
                throw new IllegalStateException("Expected one stored mango and intact support");
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var carpet = Furniture.get(StarRewards.item("furn_452"));
                Furniture.install(player.serverLevel(), player, carpet, net.minecraft.world.phys.Vec3.atBottomCenterOf(pos), 2);
                Xbgd.store(player, Xbgd.state(player), java.util.List.of(StarRewards.item("furn_83")));
                player.connection.teleport(5.5, 220, 2.5, 0, 27);
            });
        }
        if (ticks == 215) {
            for (var entry : MealNetwork.clientBackpack.entries())
                if (entry.stack().is(StarRewards.item("furn_83").getItem())) ClientPlacement.start(entry.slot(),entry.stack());
            if (!ClientPlacement.active() || !ClientPlacement.target().valid()
                    || ClientPlacement.target().point().y != 220 + CarpetFurniture.HEIGHT)
                throw new IllegalStateException("Invalid carpet placement preview");
        }
        if (ticks == 221) {
            screenshot(mc, "decoration-preview.png");
            ClientPlacement.key(org.lwjgl.glfw.GLFW.GLFW_KEY_F, org.lwjgl.glfw.GLFW.GLFW_PRESS);
        }
        if (ticks == 233) command(mc, "tp @s 5.5 220 2.5 0 20");
        if (ticks == 245) {
            if (!pos.equals(LampBlock.target(mc.player))) throw new IllegalStateException("Missing lamp target");
            screenshot(mc, "decoration-lamp.png");
            f(true);
        }
        if (ticks == 248) f(false);
        if (ticks == 256) {
            if (CarpetFurniture.top(mc.level,pos).getValue(LampBlock.LIT))
                throw new IllegalStateException("Short F did not switch off the lamp");
            attackKey(mc, true);
        }
        if (ticks == 280) {
            attackKey(mc, false);
            command(mc, "tp @s 5.5 220 3.5 0 27");
        }
        if (ticks == 290) {
            if (!ClientPlacement.active() || !ClientPlacement.target().valid()) throw new IllegalStateException("Lamp preview");
            f(true);
            f(false);
        }
        if (ticks == 302) command(mc,"tp @s 5.5 220 3.5 0 20");
        if (ticks == 312) {
            if (!pos.south().equals(LampBlock.target(mc.player)) || CarpetFurniture.top(mc.level,pos.south()).getValue(LampBlock.LIT)
                    || !CarpetFurniture.rug(mc.level.getBlockState(pos))) throw new IllegalStateException("Lamp move or light state lost");
            f(true);
        }
        if (ticks == 319 && CarpetFurniture.top(mc.level,pos.south()).getValue(LampBlock.LIT))
            throw new IllegalStateException("Long F toggled the lamp");
        if (ticks == 332) f(false);
        if (ticks == 345) {
            long lamps = 0;
            for (var entry : MealNetwork.clientBackpack.entries())
                if (entry.stack().is(StarRewards.item("furn_83").getItem())) lamps += entry.count();
            if (lamps != 1 || !CarpetFurniture.rug(mc.level.getBlockState(pos.south())) || !mc.level.isEmptyBlock(pos.south().above()))
                throw new IllegalStateException("Expected one stored lamp and an intact carpet");
            command(mc, "tp @s 5.5 220 2.5 0 27");
        }
        if (ticks == 360) {
            screenshot(mc, "decoration-carpet.png");
            f(true);
        }
        if (ticks == 397) {
            f(false);
            long rugs = 0;
            for (var entry : MealNetwork.clientBackpack.entries())
                if (entry.stack().is(StarRewards.item("furn_452").getItem())) rugs += entry.count();
            if (rugs != 1 || !mc.level.isEmptyBlock(pos)) throw new IllegalStateException("Carpet pickup failed");
            LogUtils.getLogger().info("XBGD decoration pickup smoke passed");
            stage = -1;
            mc.stop();
        }
    }

    private static void f(boolean down) {
        ClientParcels.pickupKey(GLFW_KEY_F, down ? GLFW_PRESS : GLFW_RELEASE);
    }

    private static void attackKey(Minecraft mc, boolean down) {
        var attack = mc.options.keyAttack;
        attack.setDown(down);
        if (down) KeyMapping.click(InputConstants.getKey(attack.saveString()));
    }
}
