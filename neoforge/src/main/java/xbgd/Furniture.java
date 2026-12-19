package xbgd;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

final class Furniture {
    record Need(String name, String id, int count) {
        boolean matches(ItemStack stack) {
            return stack.is(BuiltInRegistries.ITEM.get(Xbgd.id(id)))
                    || id.equals("quartz") && stack.is(Xbgd.MINED_QUARTZ.get())
                    || id.equals("iron_chunk") && stack.is(BuiltInRegistries.ITEM.get(Xbgd.id("iron_ore")))
                    || id.equals("goldflux_stone") && stack.is(BuiltInRegistries.ITEM.get(Xbgd.id("gold_ore")));
        }
        long owned(BackpackStorage storage) {
            long count = 0;
            for (var e : storage.entries()) if (matches(e.stack())) count += e.count();
            return count;
        }
    }

    record Cell(int x, int y, int z, boolean bulb, int[][] boxes) {
        BlockPos offset(int rotation) {
            return switch (rotation & 3) {
                case 0 -> new BlockPos(-x, y, -z);
                case 1 -> new BlockPos(z, y, -x);
                case 2 -> new BlockPos(x, y, z);
                default -> new BlockPos(-z, y, x);
            };
        }
    }

    record Design(String id, String name, int width, int depth, String kind, String material,
                  boolean estimated, String mount, int light, boolean lamp, List<Need> needs, List<Cell> cells) {
        int spanX(int r) { return (r & 1)==0 ? width : depth; }
        int spanZ(int r) { return (r & 1)==0 ? depth : width; }
        boolean carpet() { return kind.equals("地毯"); }
        boolean fitsOnCarpet() {
            return mount.equals("floor") && !carpet() && !kind.equals("地板") && !kind.equals("墙面")
                    && !kind.equals("道路解锁");
        }
        String label() {
            boolean wall = mount.equals("wall");
            int second = wall ? cells.stream().mapToInt(Cell::y).max().orElse(0) + 1 : depth;
            return (estimated ? "估算 " : "") + width + "×" + second + (wall ? "（墙面）" : "")
                    + (material.isBlank() ? "" : "  " + material.replace(",", "、"));
        }
        String recipe() {
            if (needs.isEmpty()) return "暂无制作配方";
            return "制作材料  " + needs.stream()
                    .map(n -> n.name + " ×" + n.count).collect(Collectors.joining("、"));
        }
        BlockPos origin(Vec3 center, int r) {
            var last = new Cell(width-1,0,depth-1,false,null).offset(r);
            return BlockPos.containing(center.x - .5 * last.getX(), center.y + .001, center.z - .5 * last.getZ());
        }
        Vec3 center(BlockPos origin, int r) {
            var last = new Cell(width-1,0,depth-1,false,null).offset(r);
            return Vec3.atBottomCenterOf(origin).add(.5 * last.getX(),0,.5 * last.getZ());
        }
        BlockState state(int i, int r) {
            return PARTS.get(id).get(i).get().defaultBlockState().setValue(FurnitureBlock.TURN, r);
        }
    }

    private record Catalog(List<String> extra, List<Design> designs) {}
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    private static final Map<String,List<DeferredBlock<FurnitureBlock>>> PARTS = new HashMap<>();
    private static final Map<String, Design> BY_ID = new LinkedHashMap<>(), BY_NAME = new HashMap<>();
    private static final Catalog DATA;
    static {
        try (var in = new InputStreamReader(Objects.requireNonNull(Furniture.class.getResourceAsStream(
                "/xbgd-furniture.json")), StandardCharsets.UTF_8)) {
            DATA = new Gson().fromJson(in, Catalog.class);
        } catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
        for (var d : DATA.designs) {
            BY_ID.put(d.id, d);
            BY_NAME.put(d.name, d);
        }
        BY_NAME.put("藤曼", BY_NAME.get("藤蔓"));
    }
    static List<String> ids() { return List.copyOf(BY_ID.keySet()); }
    static List<Design> all() { return DATA.designs; }
    static Design get(ItemStack stack) {
        return stack.getItem() instanceof BlockItem it && it.getBlock() instanceof FurnitureBlock b ? b.design : null;
    }
    static Design card(ItemStack stack) {
        return stack.is(Xbgd.IDEA_CARD.get()) ? BY_NAME.get(StarRewards.target(stack)) : null;
    }
    static void register(IEventBus bus) {
        CarpetFurniture.register(bus);
        for (String extra : DATA.extra) Xbgd.ITEMS.registerSimpleItem(extra);
        for (var d : DATA.designs) {
            var parts = new ArrayList<DeferredBlock<FurnitureBlock>>();
            for (int i = 0; i < d.cells.size(); i++) {
                int index = i;
                parts.add(BLOCKS.register(d.id + (i==0 ? "" : "_part_"+i), () -> d.lamp() ? new LampBlock(d,index) : new FurnitureBlock(d,index)));
            }
            PARTS.put(d.id, parts);
            Xbgd.ITEMS.register(d.id, () -> new BlockItem(parts.getFirst().get(), new Item.Properties()) {
                @Override public InteractionResult place(BlockPlaceContext ctx) {
                    var player = ctx.getPlayer();
                    if (player == null) return InteractionResult.FAIL;
                    int r = Math.floorMod(Math.round(player.getYRot()/90),4);
                    var target = target(player,d,r);
                    if (!target.valid()) return InteractionResult.FAIL;
                    if (player instanceof ServerPlayer server) {
                        if (!install(server.serverLevel(), server, d, target.point(), r)) return InteractionResult.FAIL;
                        if (!player.isCreative()) ctx.getItemInHand().shrink(1);
                    }
                    return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
                }
            });
        }
        BLOCKS.register(bus);
    }

    static Placement.Target target(Player player, Design d, int r) {
        return target(player,d,r,null);
    }

    private static BlockState surface(Level level, BlockPos pos, DecorationMove move) {
        return move == null ? level.getBlockState(pos) : move.underneath().getOrDefault(pos, level.getBlockState(pos));
    }

    static Placement.Target target(Player player, Design d, int r, DecorationMove move) {
        var level = player.level();
        var eye = player.getEyePosition();
        var hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(player.blockInteractionRange())),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player) {
            @Override public net.minecraft.world.phys.shapes.VoxelShape getBlockShape(
                    BlockState state, net.minecraft.world.level.BlockGetter world, BlockPos pos) {
                return super.getBlockShape(move == null ? state : move.underneath().getOrDefault(pos,state), world, pos);
            }
        });
        boolean raised = hit.getDirection() == Direction.UP && d.fitsOnCarpet()
                && CarpetFurniture.rug(surface(level,hit.getBlockPos(),move));
        var base = raised ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
        if (d.mount.equals("ceiling")) base = base.below(d.cells.stream().mapToInt(Cell::y).max().orElse(0));
        int sx = d.spanX(r), sz = d.spanZ(r);
        var center = Vec3.atBottomCenterOf(base).add(sx%2==0 ? (hit.getLocation().x < base.getX()+.5 ? -.5 : .5) : 0,
                raised ? CarpetFurniture.HEIGHT : 0, sz%2==0 ? (hit.getLocation().z < base.getZ()+.5 ? -.5 : .5) : 0);
        var origin = d.origin(center,r);
        return new Placement.Target(center, hit.getType()==HitResult.Type.BLOCK
                && raised == CarpetFurniture.rug(surface(level,origin,move)) && fits(level,player,d,origin,r,move));
    }

    private static boolean fits(Level level, Player who, Design d, BlockPos origin, int r, DecorationMove move) {
        boolean raised = CarpetFurniture.rug(surface(level,origin,move));
        if (raised && !d.fitsOnCarpet()) return false;
        int top = d.cells.stream().mapToInt(Cell::y).max().orElse(0);
        for (int i=0;i<d.cells.size();i++) {
            var c = d.cells.get(i);
            var p = origin.offset(c.offset(r));
            if (!level.hasChunkAt(p) || level.isOutsideBuildHeight(p) || !level.getWorldBorder().isWithinBounds(p)
                    || !(raised && c.y==0 ? CarpetFurniture.rug(surface(level,p,move)) : surface(level,p,move).isAir())
                    || who!=null && (!level.mayInteract(who,p)
                    || !who.mayUseItemAt(p,Direction.UP,StarRewards.item(d.id)))) return false;
            var state = d.state(i,r);
            var shape = state.getCollisionShape(level,p).move(p.getX(),p.getY() + (raised ? CarpetFurniture.HEIGHT : 0),p.getZ());
            if (raised && shape.max(Direction.Axis.Y) > p.getY()+1 && !surface(level,p.above(),move).isAir()) return false;
            if (!level.isUnobstructed(null, shape)
                    || !level.getEntitiesOfClass(GroundParcel.class,new AABB(p).move(0, raised ? CarpetFurniture.HEIGHT : 0, 0).deflate(.002),
                    q -> q.isAlive() && q.mode()==0 && !(who==null && q.decoration() && get(q.display())==d)).isEmpty())
                return false;
            if (raised) continue;
            Direction support = switch (d.mount) {
                case "wall" -> Direction.from2DDataValue(r);
                case "ceiling" -> c.y==top ? Direction.UP : null;
                case "bridge" -> c.y==0 && (c.z==0 || c.z==d.depth-1) ? Direction.DOWN : null;
                default -> c.y==0 ? Direction.DOWN : null;
            };
            if (support!=null) {
                var below = p.relative(support);
                if (!level.hasChunkAt(below)) return false;
                var block = surface(level,below,move);
                if (!block.isFaceSturdy(level,below,support.getOpposite())
                        && !(support==Direction.DOWN && block.getBlock() instanceof FurnitureBlock
                        && block.getCollisionShape(level,below).max(Direction.Axis.Y)==1)) return false;
            }
        }
        return true;
    }

    static boolean install(Level level, Player who, Design d, Vec3 point, int r) {
        return install(level,who,d,point,r,true);
    }

    static boolean install(Level level, Player who, Design d, Vec3 point, int r, boolean lit) {
        var origin = d.origin(point,r);
        if (!fits(level,who,d,origin,r,null) || !writeCells(level,origin,d,r,lit)) return false;
        if (who!=null) level.playSound(null,origin,d.state(0,r).getSoundType().getPlaceSound(),
                net.minecraft.sounds.SoundSource.BLOCKS,.8f,1f);
        return true;
    }

    static boolean writeCells(Level level, BlockPos origin, Design d, int r, boolean lit) {
        boolean raised = CarpetFurniture.rug(level.getBlockState(origin));
        for (int i=0;i<d.cells.size();i++) {
            var p = origin.offset(d.cells.get(i).offset(r));
            var state = d.state(i,r);
            if (d.lamp && !lit) state = state.setValue(LampBlock.LIT,false);
            boolean placed = raised ? CarpetFurniture.put(level,p,state)
                    : level.isEmptyBlock(p) && level.setBlock(p,state,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            if (!placed) {
                if (i>0) FurnitureBlock.removeGroup(level,origin,d,r);
                return false;
            }
        }
        for (var c : d.cells) level.updateNeighborsAt(origin.offset(c.offset(r)),d.state(0,r).getBlock());
        return true;
    }

    static void craft(ServerPlayer player, int slot) {
        if (!ParcelActions.canPickUp(player)) return;
        var storage = Xbgd.backpack(player);
        var entry = storage.get(slot);
        var d = entry==null ? null : card(entry.stack());
        if (d==null || d.needs.isEmpty()) return;
        for (var need : d.needs) {
            int remaining = need.count;
            for (var e : snapshot(storage)) {
                if (!need.matches(e.stack())) continue;
                int used = (int)Math.min(remaining,e.count());
                storage.subtract(e,used);
                remaining -= used;
                if (remaining==0) break;
            }
            if (remaining!=0) {
                player.displayClientMessage(Component.literal("材料不足  "+need.name+" ×"+remaining),true);
                return;
            }
        }
        var result = StarRewards.item(d.id);
        storage.add(result);
        Xbgd.saveBackpack(player,storage);
        Xbgd.commit(player,Xbgd.state(player));
        CatchJournal.publish(player,CatchJournal.pickup(result,ItemStack.EMPTY));
        player.playNotifySound(net.minecraft.sounds.SoundEvents.WOOD_PLACE,net.minecraft.sounds.SoundSource.PLAYERS,.75f,1.15f);
    }
    private static List<BackpackStorage.Entry> snapshot(BackpackStorage storage) {
        var list = new ArrayList<BackpackStorage.Entry>();
        storage.entries().forEach(list::add);
        return list;
    }
}
