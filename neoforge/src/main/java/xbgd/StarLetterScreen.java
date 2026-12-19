package xbgd;

import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

final class StarLetterScreen extends Screen {
    private final int slot;
    private final long start = Util.getMillis();
    private int scroll, maxScroll;
    private long sent;

    StarLetterScreen(int slot) {
        super(Component.translatable("screen.xbgd.star_claim"));
        this.slot = slot;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (StarRewards.preview(MealNetwork.clientBackpack, slot).isEmpty()) onClose();
    }

    private void claim() {
        if (sent != 0 && Util.getMillis() - sent < 1000) return;
        sent = Util.getMillis();
        MealNetwork.send(MealNetwork.Action.CLAIM_STAR, slot);
    }

    // The 392 × 224 letter occupies about half the screen width, capped on ultrawide displays.
    private static final int CENTER_X = 204, CENTER_Y = 133;
    private float scale() { return Math.min(width / 760f, height / 340f); }
    private double localX(double x) { return (x - width / 2f) / scale() + CENTER_X; }
    private float slide() { return (1 - MealArt.smooth((Util.getMillis()-start)/220f)) * 13; }
    private double localY(double y) { return (y - height / 2f - slide()) / scale() + CENTER_Y; }
    private boolean overClaim(double x, double y) { return Math.abs(x-CENTER_X) <= 55 && y >= 239 && y <= 265; }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) return true;
        x = localX(x);
        y = localY(y);
        if (overClaim(x,y)) claim();
        else if (Math.hypot(x-411, y-15) <= 11) onClose();
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_SPACE) { claim(); return true; }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.clamp(scroll - (int)Math.signum(dy), 0, maxScroll);
        return true;
    }

    private static String story(ItemStack stack) {
        if (stack.is(Xbgd.RECIPE_CARD.get())) return switch (StarRewards.target(stack)) {
            case "dish_recipe_60", "dish_recipe_40", "dish_recipe_2" -> StarRewards.target(stack);
            default -> "recipe";
        };
        if (stack.is(Xbgd.IDEA_CARD.get())) return "design";
        if (StarRewards.furniture(stack)) return "furniture";
        if (MealState.Meal.of(stack) != null) return "meal";
        return OrchardTree.isTimber(stack) ? "timber" : "pebbles";
    }

    static void drawRecipeCard(GuiGraphics gui, ItemStack stack, int cx, int cy, int size) {
        gui.pose().pushPose();
        gui.pose().translate(cx, cy, 0);
        gui.pose().mulPose(Axis.ZP.rotationDegrees(14));
        gui.pose().scale(size / 40f, size / 40f, 1);
        MealArt.roundedPanel(gui,-14,-17,28,34,3,0xff433e2f);
        MealArt.roundedPanel(gui,-13,-16,26,32,2,0xff758e3b);
        MealArt.roundedPanel(gui,-13,-16,26,12,2,0xffb7c14e);
        MealArt.roundedPanel(gui,-11,-14,22,28,2,0xffe6dcb1);
        gui.pose().popPose();
        var dish = MealState.Meal.byId(StarRewards.target(stack));
        if (dish != null) {
            BackpackScreen.drawItem(gui, new ItemStack(dish.item()), cx, cy, size * 3 / 4);
            return;
        }
        MealArt.drawItemIcon(gui,"recipe_card",
                cx - size/4,cy - size/4,size/2);
    }

    private void label(GuiGraphics gui, Component message, int x, int y, int max, int color, boolean bold) {
        var text = message.copy().withStyle(s -> s.withBold(bold));
        float s = Math.min(1f, max / (float)Math.max(1,font.width(text)));
        gui.pose().pushPose();
        gui.pose().translate(x,y,0);
        gui.pose().scale(s,s,1);
        gui.drawString(font,text,-font.width(text)/2,0,color,false);
        gui.pose().popPose();
    }

    @Override public void render(GuiGraphics gui, int mx, int my, float partial) {
        var reward = StarRewards.preview(MealNetwork.clientBackpack, slot);
        if (reward.isEmpty()) return;
        String key = story(reward);
        int border = 0xffdfcc89;
        int accent = 0xffcfb55f;
        int ink = 0xff695339;
        int paper = 0xfffffce8;
        float fade = MealArt.smooth((Util.getMillis()-start)/220f);
        gui.flush();
        minecraft.gameRenderer.processBlurEffect(fade);
        minecraft.getMainRenderTarget().bindWrite(false);
        gui.fill(0,0,width,height,0x4831223d);
        gui.pose().pushPose();
        gui.pose().translate(width/2f,height/2f + slide(),0);
        gui.pose().scale(scale(),scale(),1);
        gui.pose().translate(-CENTER_X,-CENTER_Y,0);
        MealArt.roundedPanel(gui,9,3,392,225,38,0x55362423);
        MealArt.roundedPanel(gui,8,0,392,224,38,border);
        for (int i=38;i<365;i+=27) {
            gui.pose().pushPose();
            gui.pose().translate(i,193,0);
            gui.pose().mulPose(Axis.ZP.rotationDegrees(43));
            gui.fill(0,-14,11,32,0x13ffffff);
            gui.pose().popPose();
        }
        MealArt.roundedPanel(gui,17,11,374,178,30,paper);
        for (int x=31;x<385;x+=14) for (int y=23;y<180;y+=14)
            if (Math.abs(x-204)<161 || Math.abs(y-100)<66) MealArt.disc(gui,x,y,1,0xfff7f2db);
        MealArt.roundedPanel(gui,56,42,98,98,12,0xfffaf4df);
        MealArt.disc(gui,105,42,7,0xfffaf4df);
        MealArt.roundedPanel(gui,102,36,5,10,2,0xffe9dbb4);
        BackpackScreen.drawItem(gui,reward,105,91,79);
        label(gui,reward.getHoverName(),105,146,155,0xffc7940b,true);
        String kind = switch (key) {
            case "pebbles" -> "letter.xbgd.mineral";
            case "timber" -> "letter.xbgd.wood";
            case "meal" -> "letter.xbgd.food";
            case "furniture" -> "screen.xbgd.category.furniture";
            case "design" -> "item.xbgd.idea_card";
            default -> "item.xbgd.recipe_card";
        };
        label(gui,Component.translatable(kind),105,162,135,0xffb6ac94,false);
        // Postmark, ruled paper and signature.
        for (int i=0;i<3;i++) for (int x=297;x<323;x++)
            gui.fill(x,33+i*6+(int)(1.6*Math.sin(x*.4)),x+1,35+i*6+(int)(1.6*Math.sin(x*.4)),0xfff6eed2);
        MealArt.roundedPanel(gui,329,23,33,33,5,0xfff6efd6);
        MealArt.roundedPanel(gui,332,26,27,27,5,0xffe4d69e);
        gui.pose().pushPose();
        gui.pose().translate(345,39,0);
        BackpackIcons.draw(gui,"spark",19,0xfffaf5d3);
        gui.pose().popPose();
        var lines = font.split(Component.translatable("letter.xbgd."+key).withStyle(net.minecraft.ChatFormatting.BOLD),163);
        maxScroll = Math.max(0,lines.size()-4);
        for (int row=0;row<4;row++) {
            int y=70+row*18;
            for (int x=201;x<365;x+=3) gui.fill(x,y+12,x+1,y+13,0xffd9d1b4);
            if (row+scroll<lines.size()) gui.drawString(font,lines.get(row+scroll),201,y,ink,false);
        }
        if (maxScroll>0) {
            MealArt.roundedPanel(gui,375,68,3,72,1,0xfffaf4df);
            int h=288/lines.size();
            MealArt.roundedPanel(gui,375,68+(72-h)*scroll/maxScroll,3,h,1,0xffded7c1);
        }
        var signature=Component.translatable("letter.xbgd."+key+".from");
        int sw = Math.min(138,font.width(signature));
        label(gui,signature,364-sw/2,150,138,0xffc2b697,true);
        gui.pose().pushPose();
        gui.pose().translate(354-sw,154,0);
        BackpackIcons.draw(gui,"spark",8,0xffd2c69f);
        gui.pose().popPose();
        label(gui,Component.literal("LoomiX Co."),204,200,96,accent,true);
        boolean closeHovered = Math.hypot(localX(mx)-411, localY(my)-15) <= 11;
        MealArt.disc(gui,411,15,9,closeHovered ? 0xff87603c : 0xff39302a);
        gui.pose().pushPose();
        gui.pose().translate(411,15,0);
        gui.pose().mulPose(Axis.ZP.rotationDegrees(45));
        MealArt.roundedPanel(gui,-6,-2,12,4,2,paper);
        MealArt.roundedPanel(gui,-2,-6,4,12,2,paper);
        gui.pose().popPose();
        boolean hover = overClaim(localX(mx),localY(my));
        MealArt.roundedPanel(gui,CENTER_X-55,239,110,26,13,hover ? 0xffffe692 : paper);
        MealArt.disc(gui,CENTER_X-39,252,7,0xffefe8bf);
        MealArt.disc(gui,CENTER_X-39,252,3,paper);
        label(gui,title,CENTER_X,247,77,ink,true);
        gui.pose().popPose();
    }
}
