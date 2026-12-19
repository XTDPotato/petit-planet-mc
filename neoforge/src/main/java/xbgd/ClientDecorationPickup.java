package xbgd;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

final class ClientDecorationPickup {
    private static DecorationPickup.Target holding;
    private static int ticks;
    private static boolean wasDown, claimed, storing;

    static void reset() {
        holding=null;
        ticks=0;
        wasDown=claimed=storing=false;
    }

    static boolean empty(Minecraft mc) {
        return DecorationPickup.emptyHands(mc.player) && !ClientShowcase.visible(mc.player)
                && !ClientTongs.equipped(mc.player);
    }

    private static DecorationPickup.Target aim(Minecraft mc) {
        if (!ClientParcels.canPickUp(mc) || ClientExhaustion.movementLocked(mc.player)
                || ClientPlacement.active() || mc.hitResult instanceof EntityHitResult)
            return null;
        return DecorationPickup.target(mc.player);
    }

    static boolean intercept(Minecraft mc) {
        return claimed || aim(mc)!=null;
    }

    static void release() {
        // A release and a new press can both happen between client ticks.
        wasDown = claimed = false;
        if (holding != null && !storing) cancel();
    }

    private static void cancel() {
        send(DecorationPickup.Phase.CANCEL);
        holding = null;
        ticks = 0;
    }

    static boolean pressF(Minecraft mc) {
        var target = aim(mc);
        if (target == null) return false;
        if (holding != null || claimed) return true;
        holding = target;
        ticks = 0;
        storing = true;
        send(DecorationPickup.Phase.START);
        return true;
    }

    static void releaseF(Minecraft mc) {
        if (!storing || holding == null) return;
        var target = holding;
        cancel();
        if (target.entity() != 0 || !target.equals(aim(mc))) return;
        // Only a short press on the same lamp toggles it.
        var pos = LampBlock.target(mc.player);
        if (pos != null) {
            boolean lit = CarpetFurniture.top(mc.level, pos).getValue(LampBlock.LIT);
            PacketDistributor.sendToServer(new MealNetwork.LampRequest(pos, !lit));
        }
    }

    static void tick(Minecraft mc) {
        if (mc.level==null || mc.player==null) {
            reset();
            return;
        }
        boolean down = mc.options.keyAttack.isDown();
        boolean pressed = down && !wasDown;
        if (!down && wasDown) release();
        wasDown = down;
        if (holding==null && !pressed) return;
        var target = (holding != null && storing || empty(mc)) ? aim(mc) : null;
        if (holding!=null) {
            if (!holding.equals(target)) {
                cancel();
            } else if (++ticks>=DecorationPickup.HOLD_TICKS) {
                send(DecorationPickup.Phase.FINISH);
                holding=null;
            }
        } else if (target!=null) {
            holding=target;
            claimed=true;
            storing=false;
            ticks=0;
            send(DecorationPickup.Phase.START_MOVE);
        }
    }

    private static void send(DecorationPickup.Phase phase) {
        PacketDistributor.sendToServer(new DecorationPickup.Request(holding,phase));
    }

    static boolean hint(GuiGraphics gui, Minecraft mc) {
        var target=aim(mc);
        if (target==null) return false;
        int x=gui.guiWidth()*3/4, y=gui.guiHeight()*3/5;
        if (target.entity()==0) {
            var state=CarpetFurniture.top(mc.level, target.pos());
            if (state.getBlock() instanceof LampBlock) {
                var label=Component.translatable(state.getValue(LampBlock.LIT) ? "screen.xbgd.lamp.off" : "screen.xbgd.lamp.on");
                var key=KeyboardIcons.get(org.lwjgl.glfw.GLFW.GLFW_KEY_F);
                key.draw(gui,x-49-key.width(),y-KeyboardIcons.HEIGHT/2);
                MealArt.roundedPanel(gui,x-43,y-9,86,19,7,MealArt.DARK);
                gui.drawString(mc.font,label,x-mc.font.width(label)/2,y-4,MealArt.LIGHT,false);
                y+=23;
            }
        }
        boolean progress = target.equals(holding);
        action(gui, mc, x, y, true, empty(mc) ? "screen.xbgd.decoration.move" : "screen.xbgd.decoration.empty",
                progress && !storing);
        action(gui, mc, x, y+23, false, "screen.xbgd.decoration.store", progress && storing);
        return true;
    }

    private static void action(GuiGraphics gui, Minecraft mc, int x, int y, boolean mouse, String text, boolean progress) {
        var label=Component.translatable(text);
        int w=Math.max(86,mc.font.width(label)+14);
        if (mouse) MealArt.icon(gui,"precision/mouse_left",x-w/2-21,y-7,15);
        else {
            var key=KeyboardIcons.get(org.lwjgl.glfw.GLFW.GLFW_KEY_F);
            key.draw(gui,x-w/2-6-key.width(),y-KeyboardIcons.HEIGHT/2);
        }
        MealArt.roundedPanel(gui,x-w/2,y-9,w,19,7,MealArt.DARK);
        gui.drawString(mc.font,label,x-mc.font.width(label)/2,y-4,MealArt.LIGHT,false);
        if (progress) {
            gui.enableScissor(x-w/2,y-9,x-w/2+w*ticks/DecorationPickup.HOLD_TICKS,y+10);
            MealArt.roundedPanel(gui,x-w/2,y-9,w,19,7,MealArt.CHECK);
            gui.drawString(mc.font,label,x-mc.font.width(label)/2,y-4,MealArt.TEXT,false);
            gui.disableScissor();
        }
    }
}
