package xbgd;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import xbgd.mixin.CreativeTabAccess;

final class CreativeCategories {
    private static final BackpackScreen.Category[] categories = BackpackScreen.Category.values();
    private static CreativeModeInventoryScreen current;
    private static int selected;

    static void register() {
        NeoForge.EVENT_BUS.addListener(CreativeCategories::render);
        NeoForge.EVENT_BUS.addListener(CreativeCategories::click);
    }

    private static boolean active(CreativeModeInventoryScreen screen) {
        if (CreativeTabAccess.xbgd$selectedTab() != Xbgd.CREATIVE_TAB.get()) {
            current = null;
            return false;
        }
        if (current != screen) {
            current = screen;
            selected = 0;
        }
        return true;
    }

    private static int x(CreativeModeInventoryScreen screen) { return Math.max(0, screen.getGuiLeft() - 20); }
    private static int y(CreativeModeInventoryScreen screen) { return screen.getGuiTop() + 4; }

    private static void render(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof CreativeModeInventoryScreen screen) || !active(screen)) return;
        var gui = event.getGuiGraphics();
        Component tooltip = null;
        int x = x(screen);
        for (int i = 0; i <= categories.length; i++) {
            int y = y(screen) + i * 18;
            boolean over = event.getMouseX() >= x && event.getMouseX() < x+19
                    && event.getMouseY() >= y && event.getMouseY() < y+17;
            boolean on = selected == i;
            gui.fill(x,y,x+20,y+17,0xff383735);
            gui.fill(x+1,y+1,x+20,y+16,on ? 0xff56534e : over ? 0xffffedc9 : 0xffc5c4bd);
            int ink = on ? 0xfffff9dd : 0xff403c36;
            if (i == 0) {
                for (int j=0;j<9;j++) {
                    int col=x+5+j%3*4, row=y+3+j/3*4;
                    gui.fill(col,row,col+3,row+3,ink);
                }
            } else {
                gui.pose().pushPose();
                gui.pose().translate(x+10,y+8,0);
                BackpackIcons.draw(gui,categories[i-1].id,11,ink);
                gui.pose().popPose();
            }
            if (over) tooltip = i==0 ? Component.translatable("screen.xbgd.backpack.filter.all") : categories[i-1].title();
        }
        if (tooltip != null) gui.renderTooltip(Minecraft.getInstance().font, tooltip, event.getMouseX(),event.getMouseY());
    }

    private static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof CreativeModeInventoryScreen screen) || event.getButton()!=0 || !active(screen)) return;
        double dx=event.getMouseX()-x(screen), dy=event.getMouseY()-y(screen);
        if (dx<0 || dx>=20 || dy<0 || dy>=18*(categories.length+1) || dy%18>=17) return;
        selected=(int)dy/18;
        var menu=screen.getMenu();
        menu.items.clear();
        for (var stack : Xbgd.CREATIVE_TAB.get().getDisplayItems()) {
            if (selected==0 || matches(categories[selected-1],stack)) menu.items.add(stack);
        }
        ((CreativeTabAccess)screen).xbgd$setScroll(0);
        menu.scrollTo(0);
        event.setCanceled(true);
    }

    private static boolean matches(BackpackScreen.Category category, ItemStack stack) {
        if (category.matchingFilter(stack)!=null) return true;
        if (category!=BackpackScreen.Category.TOOLS) return false;
        for (var candidate : categories) if (candidate.matchingFilter(stack)!=null) return false;
        return true;
    }
}
