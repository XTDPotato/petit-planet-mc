package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import xbgd.OrchardTree.Species;

// Integer coordinates are vanilla model pixels. A wide face repeats a block texture
// every 16 pixels, so small fruit, leaves and logs have the same texel density.
final class OrchardMesh {
    private record Vertex(float x, float y, float z, float u, float v, int color, int nx, int ny, int nz) {}
    private final ArrayList<Vertex> vertices = new ArrayList<>();
    private final Map<String,TextureAtlasSprite> sprites = new HashMap<>();
    private final Species kind;
    private final boolean snow;
    private final String bark, leaves;
    private final int green;
    private static final int WHITE = 0xffffff;

    private OrchardMesh(Species kind, boolean snow, boolean autumn) {
        this.kind = kind;
        this.snow = snow;
        bark = switch (kind) {
            case GINKGO -> "stripped_birch_log";
            case FIR, PINE -> "spruce_log";
            case APPLE -> "mangrove_log";
            case PLUM -> "cherry_log";
            case BAMBOO -> "bamboo_block";
            case PEACH -> "stripped_cherry_log";
            case CACTUS -> "cactus_side";
            case DRAGON -> "acacia_log";
            case BAOBAB -> "stripped_jungle_log";
            case MANGO, AVOCADO -> "jungle_log";
            default -> "oak_log";
        };
        leaves = switch (kind) {
            case FIR, PINE -> "spruce_leaves";
            case GINKGO, BAMBOO -> "birch_leaves";
            case MANGO, AVOCADO, BAOBAB -> "jungle_leaves";
            default -> "oak_leaves";
        };
        green = switch (kind) {
            case GINKGO -> autumn ? 0xffb62e : 0xd5ef42;
            case FIR -> 0x54967a;
            case APPLE -> 0x82d46a;
            case BAMBOO -> 0xc6ee62;
            case PLUM -> 0x5fab50;
            case PEACH -> 0x97cd71;
            case FLAME -> 0x8edd51;
            case BAOBAB -> 0x709437;
            case DRAGON -> 0x98c04a;
            case MANGO -> 0x95bd41;
            case AVOCADO -> 0x55bb79;
            case PINE -> 0x8cd552;
            case CACTUS -> 0x75ffc9;
        };
    }

    void draw(PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        for (var v : vertices)
            out.addVertex(pose, v.x, v.y, v.z).setColor(v.color).setUv(v.u, v.v)
                    .setOverlay(overlay).setLight(light).setNormal(pose, v.nx, v.ny, v.nz);
    }

    private TextureAtlasSprite sprite(String name) {
        return sprites.computeIfAbsent(name, n -> Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(ResourceLocation.withDefaultNamespace("block/" + n)));
    }

    // The horizontal axis of each face goes right as seen from outside.
    private void face(String texture, int tint, int nx, int ny, int nz, float x, float y, float z, int w, int h) {
        var s = sprite(texture);
        for (int j = 0; j < h; j += 16) for (int i = 0; i < w; i += 16) {
            int width = Math.min(w - i, 16), height = Math.min(h - j, 16);
            for (int k = 0; k < 4; k++) {
                boolean right = k == 1 || k == 2, top = k >= 2;
                int a = i + (right ? width : 0), b = j + (top ? height : 0);
                float u = (right ? width - .01f : .01f) / 16;
                float v = (top ? .01f : height - .01f) / 16;
                vertices.add(new Vertex((x + (ny == 0 ? nz : 1) * a) / 16, (y + (ny == 0 ? b : 0)) / 16,
                        (z - nx * a - ny * b) / 16, s.getU(u), s.getV(v), 0xff000000 | tint, nx, ny, nz));
            }
        }
    }

    private void box(String texture, int color, int x, int y, int z, int w, int h, int d) {
        face(texture, color, 0, 0, 1, x, y, z+d, w, h);
        face(texture, color, 0, 0,-1, x+w, y, z, w, h);
        face(texture, color, 1, 0, 0, x+w, y, z+d, d, h);
        face(texture, color,-1, 0, 0, x, y, z, d, h);
        String end = texture.endsWith("_log") || texture.equals("bamboo_block") ? texture + "_top"
                : texture.equals("cactus_side") ? "cactus_top" : texture;
        face(end, color, 0, 1, 0, x, y+h, z+d, w, d);
        face(end, color, 0,-1, 0, x, y, z, w, d);
    }

    private void wood(int x, int y, int z, int w, int h, int d) {
        if (kind == Species.CACTUS && w > 2 && d > 2)
            box("green_wool", WHITE, x+1,y+1,z+1,w-2,h-2,d-2);
        box(bark, WHITE, x,y,z,w,h,d);
    }

    private void leaf(int x, int y, int z, int w, int h, int d, int tint) {
        if (w > 2 && h > 2 && d > 2) {
            box("stone", tint, x+1,y+1,z+1,w-2,h-2,d-2);
            box(leaves, tint, x,y,z,w,h,d);
        } else {
            box("stone", tint, x,y,z,w,h,d);
        }
        if (snow) box("snow", WHITE, x,y+h,z,w,1,d);
    }

    private void sapling(boolean young) {
        int h = young ? 18 : 9, r = young ? 2 : 1;
        wood(-r,0,-r,2*r,h,2*r);
        if (kind == Species.CACTUS) {
            wood( r, h-5,-1,3,2,2);
            wood( r+1,h-3,-1,2,4,2);
            if (young) wood(-5,7,-1,3,5,2);
            return;
        }
        int n = young ? 10 : 6;
        leaf(-n,h-1,-2,n,2,5,green);
        leaf(0,h,-3,n,2,5,green);
        leaf(-2,h+1,-2,4,young ? 6 : 4,4,green);
        if (young) {
            leaf(-3,h-6,-8,6,3,7,green);
            leaf(-3,h-5,1,6,3,7,green);
            leaf(-8,h+1,-2,5,2,4,green);
            leaf(3,h+2,-2,5,2,4,green);
        }
    }

    // A stepped square crown with clipped corners.
    private void tier(int x, int y, int z, int r, int h, int cut, int tint) {
        leaf(x-r,y,z-r+cut,2*r,h,2*(r-cut),tint);
        leaf(x-r+cut,y,z-r,2*(r-cut),h,cut,tint);
        leaf(x-r+cut,y,z+r-cut,2*(r-cut),h,cut,tint);
    }

    private void flower(int x, int y, int z, boolean side) {
        int tint = kind == Species.PEACH ? 0xffa8c7 : 0xffd126;
        box("white_wool",tint,x-(side?1:2),y-1,z-(side?2:1),side?2:5,3,side?5:2);
        box("white_wool",tint,x-1,y-2,z-1,side?2:3,1,side?3:2);
        box("white_wool",tint,x-1,y+2,z-1,side?2:3,1,side?3:2);
        box("orange_concrete",WHITE,x-(side?2:0),y,z-(side?0:2),side?4:1,1,side?1:4);
    }

    private void broadleaf() {
        int bottom = kind == Species.GINKGO && green == 0xffb62e ? 0xffdf56 : green;
        tier(0,30,0,22,9,6,bottom);
        tier(0,39,0,17,8,5,green);
        tier(0,47,0,10,6,3,kind == Species.GINKGO && green == 0xffb62e ? 0xff852c : green);
        if (kind == Species.PEACH || kind == Species.FLAME) {
            for (int s : new int[]{-1,1}) {
                flower(-10,34,22*s,false);
                flower(6,36,22*s,false);
                flower(-4,42,17*s,false);
                flower(8,44,17*s,false);
                flower(1,50,10*s,false);
                flower(22*s,36,8,true);
                flower(22*s,33,-9,true);
                flower(17*s,43,1,true);
                flower(10*s,49,-3,true);
            }
        }
    }

    private void mature() {
        int r = kind.halfWidth();
        wood(-r,0,-r,2*r,32,2*r);
        if (r >= 5 && r < 8) {
            wood(-r-2,0,-3,2,5,6);
            wood(r,0,-3,2,5,6);
            wood(-3,0,r,6,5,2);
            wood(-3,0,-r-2,6,5,2);
        }
        switch (kind) {
            case FIR -> {
                for (int i=0; i<4; i++) tier(0,25+8*i,0,20-4*i,8,6-i,green);
                leaf(-4,57,-4,8,5,8,green);
            }
            case PINE -> {
                wood(-16,22,-3,28,4,6);
                wood(-16,26,-2,4,4,4);
                tier(-14,28,0,12,6,4,green);
                tier(12,25,0,11,7,4,green);
                tier(0,32,0,16,7,5,green);
                tier(0,39,0,9,5,3,green);
            }
            case BAMBOO -> {
                for (int y : new int[]{3, 19, 27}) box("green_wool", WHITE,-4,y,-4,8,2,8);
                tier(0,30,0,15,6,5,green);
                tier(0,36,0,10,6,3,green);
                leaf(-5,42,-5,10,4,10,green);
                for (int s : new int[]{-1,1}) leaf(s*15-3,26,-3,6,5,6,green);
            }
            case CACTUS -> {
                wood(-4,32,-4,8,12,8);
                wood(-15,21,-3,11,6,6);
                wood(-15,27,-3,6,10,6);
                wood(4,24,-3,12,6,6);
                wood(10,30,-3,6,10,6);
                wood(-2,28,4,5,5,8);
                wood(-2,33,7,5,5,5);
            }
            case BAOBAB, DRAGON -> {
                for (int s : new int[]{-1,1}) {
                    wood(s<0?-17:r,23,-3,17-r,6,6);
                    wood(s*14-3,29,-3,6,4,6);
                    wood(-3,23,s<0?-17:r,6,6,17-r);
                    wood(-3,29,s*14-3,6,4,6);
                }
                if (kind == Species.BAOBAB) {
                    tier(0,32,0,27,7,9,green);
                    tier(0,39,0,16,5,5,green);
                } else {
                    for (int s : new int[]{-1,1}) {
                        tier(s*15,32,0,11,8,4,green);
                        tier(0,32,s*15,11,8,4,green);
                    }
                    tier(0,38,0,13,7,5,green);
                }
            }
            default -> broadleaf();
        }
    }

    static OrchardMesh tree(Species species, int stage, boolean snow, boolean autumn) {
        var m = new OrchardMesh(species, snow, autumn);
        if (stage == 2) m.mature();
        else m.sapling(stage == 1);
        return m;
    }

    static OrchardMesh scars(Species species, int count) {
        var m = new OrchardMesh(species,false,false);
        int r = species.halfWidth();
        // Each cell is one bark pixel. Add the opposing notch, then widen the lower cut.
        for (int x=-r+1; x<r; x++) {
            int rise = r == 3 ? Integer.signum(x) : Math.floorDiv(x+1,3);
            for (int y=-3; y<=3; y++) {
                boolean first = y == rise;
                boolean second = count >= 2 && y == 2-rise && x >= -3;
                boolean third = count >= 3 && (y == rise-1 || (y == rise-2 && x < r-2));
                if (first || second || third)
                    m.face("white_wool", third ? 0xe8a955 : second ? 0xffd782 : 0xffea9a,
                            0,0,1,x,14+y,r+.02f,1,1);
            }
        }
        return m;
    }
}
