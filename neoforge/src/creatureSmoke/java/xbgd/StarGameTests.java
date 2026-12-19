package xbgd;

import java.util.HashSet;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class StarGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void decorationsAreNotLoosePickups(GameTestHelper helper) {
        var level=helper.getLevel();
        var pos=helper.absolutePos(net.minecraft.core.BlockPos.ZERO).atY(265);
        var player=CreatureGameTests.mockPlayer(helper);
        try {
            var item=StarRewards.item("apple");
            var point=net.minecraft.world.phys.Vec3.atBottomCenterOf(pos);
            var parcel=GroundParcel.decoration(level,item,point,0);
            level.addFreshEntity(parcel);
            player.setPos(point.add(0,0,-1.5));
            player.setYRot(0);
            player.setYHeadRot(0);
            player.setXRot((float)Math.toDegrees(Math.atan2(player.getEyeY()-pos.getY()-DecorationSize.of(item).height()/2,1.5)));
            var target=DecorationPickup.target(player);
            helper.assertTrue(target!=null && target.entity()==parcel.getId(),"Could not aim at placed item");
            helper.assertTrue(!parcel.inRange(player,5),"Decoration included in F pickup");
            parcel.pickUp(player);
            GroundParcel.pickUpNearby(player);
            helper.assertTrue(parcel.mode()==0,"F removed decoration");
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(net.minecraft.world.item.Items.STICK));
            helper.assertTrue(!DecorationPickup.emptyHands(player),"Held tool ignored");
            parcel.discard();
        } finally {
            ParcelActions.clear(player);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void decorationRequiresContinuousEmptyHandHold(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(net.minecraft.core.BlockPos.ZERO).atY(257);
        var point = net.minecraft.world.phys.Vec3.atBottomCenterOf(pos);
        var player = CreatureGameTests.mockPlayer(helper);
        player.setNoGravity(true);
        player.setPos(point.add(0, 0, -1.5));
        player.setYRot(0);
        player.setYHeadRot(0);
        var item = StarRewards.item("apple");
        player.setXRot((float)Math.toDegrees(Math.atan2(player.getEyeY() - point.y - DecorationSize.of(item).height()/2, 1.5)));
        var parcel = GroundParcel.decoration(level, item, point, 0);
        parcel.setNoGravity(true);
        level.addFreshEntity(parcel);
        var target = DecorationPickup.target(player);
        helper.assertTrue(target != null && target.entity() == parcel.getId(), "Missing pickup target");
        var start = new DecorationPickup.Request(target, DecorationPickup.Phase.START);
        var finish = new DecorationPickup.Request(target, DecorationPickup.Phase.FINISH);
        int duration = DecorationPickup.HOLD_TICKS + 1;
        DecorationPickup.handle(player, start);
        DecorationPickup.handle(player, finish);
        helper.runAfterDelay(duration, () -> {
            DecorationPickup.tick(player);
            helper.assertTrue(parcel.mode() == 0, "Early finish was queued for later pickup");
            DecorationPickup.handle(player, new DecorationPickup.Request(target, DecorationPickup.Phase.START_MOVE));
            player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(net.minecraft.world.item.Items.STICK));
            DecorationPickup.tick(player);
            player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, ItemStack.EMPTY);
        });
        helper.runAfterDelay(2 * duration, () -> {
            DecorationPickup.handle(player, finish);
            DecorationPickup.tick(player);
            helper.assertTrue(parcel.mode() == 0, "Changing hands did not interrupt pickup");
            DecorationPickup.handle(player, start);
            player.setYRot(90);
            player.setYHeadRot(90);
            helper.assertTrue(!target.equals(DecorationPickup.target(player)), "Mock player still aiming at the apple");
            DecorationPickup.tick(player);
            player.setYRot(0);
            player.setYHeadRot(0);
        });
        helper.runAfterDelay(3 * duration, () -> {
            DecorationPickup.handle(player, finish);
            DecorationPickup.tick(player);
            helper.assertTrue(parcel.mode() == 0, "Looking away did not interrupt pickup");
            DecorationPickup.handle(player, start);
        });
        helper.runAfterDelay(4 * duration, () -> {
            try {
                DecorationPickup.handle(player, finish);
                DecorationPickup.tick(player);
                helper.assertTrue(parcel.mode() == 2, "Full empty-hand hold did not start pickup");
            } finally {
                parcel.discard();
                ParcelActions.clear(player);
                level.getServer().getPlayerList().remove(player);
            }
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void lampSwitchAndPickup(GameTestHelper helper) {
        var level=helper.getLevel();
        var pos=helper.absolutePos(net.minecraft.core.BlockPos.ZERO).atY(286);
        int lamps=0;
        for (var d:Furniture.all()) {
            if (!d.lamp()) continue;
            lamps++;
            helper.assertTrue(d.cells().stream().anyMatch(Furniture.Cell::bulb),"Missing light source "+d.id());
            for (int i=0;i<d.cells().size();i++) {
                var on=d.state(i,0);
                var off=on.setValue(LampBlock.LIT,false);
                helper.assertTrue(on.getValue(LampBlock.LIT) && on.getLightEmission(level,pos)==(d.cells().get(i).bulb()?12:0)
                        && off.getLightEmission(level,pos)==0,"Bad emission "+d.id());
            }
        }
        helper.assertTrue(lamps==68,"Incomplete lamp catalogue");
        var player=CreatureGameTests.mockPlayer(helper);
        var stack=StarRewards.item("furn_83");
        var lamp=Furniture.get(stack);
        level.setBlockAndUpdate(pos.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        try {
            player.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2.5);
            player.setYRot(0);
            player.setYHeadRot(0);
            player.setXRot((float)Math.toDegrees(Math.atan2(player.getEyeY()-pos.getY()-.5,3)));
            helper.assertTrue(Furniture.install(level,player,lamp,lamp.center(pos,1),1),"Streetlamp placement failed");
            helper.assertTrue(pos.equals(LampBlock.target(player)),"Did not hit pole: "+player.pick(5,1,false)
                    +" eye "+player.getEyePosition()+" dir "+player.getViewVector(1)+" goal "+pos);
            LampBlock.use(player,new MealNetwork.LampRequest(pos.above(),false));
            helper.assertTrue(level.getBlockState(pos).getValue(LampBlock.LIT),"Accepted wrong target");
            for (boolean lit:new boolean[]{false,false,true,false}) {
                LampBlock.use(player,new MealNetwork.LampRequest(pos,lit));
                for (int i=0;i<lamp.cells().size();i++) {
                    var p=pos.offset(lamp.cells().get(i).offset(1));
                    helper.assertTrue(level.getBlockState(p)==lamp.state(i,1).setValue(LampBlock.LIT,lit),
                            "Lamp parts lost sync");
                }
            }
            var target=DecorationPickup.target(player);
            helper.assertTrue(target!=null && target.pos().equals(pos),"Pole failed pickup targeting");
            var start=new DecorationPickup.Request(target,DecorationPickup.Phase.START);
            var finish=new DecorationPickup.Request(target,DecorationPickup.Phase.FINISH);
            DecorationPickup.handle(player,start);
            DecorationPickup.handle(player,finish);
            DecorationPickup.tick(player);
            helper.assertTrue(!level.isEmptyBlock(pos),"Brief press removed lamp");
            DecorationPickup.handle(player,new DecorationPickup.Request(target,DecorationPickup.Phase.CANCEL));
            player.setShiftKeyDown(true);
            LampBlock.use(player,new MealNetwork.LampRequest(pos,true));
            helper.assertTrue(level.getBlockState(pos).getValue(LampBlock.LIT),"Shift+F collected lamp");
            LampBlock.use(player,new MealNetwork.LampRequest(pos,false));
            var state=level.getBlockState(pos);
            ((FurnitureBlock)state.getBlock()).collect(player,pos,state);
            helper.assertTrue(level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above()),"Off lamp left orphan");
            long count=0;
            for (var e:Xbgd.backpack(player).entries()) if (e.stack().is(stack.getItem())) count+=e.count();
            helper.assertTrue(count==1,"Lamp was lost or duplicated");
        } finally {
            ParcelActions.clear(player);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void deskCanBePlacedAndRecovered(GameTestHelper helper) {
        var level = helper.getLevel();
        var floor = helper.absolutePos(net.minecraft.core.BlockPos.ZERO).atY(279);
        var center = new net.minecraft.world.phys.Vec3(floor.getX()+.5, floor.getY()+1, floor.getZ()+.5);
        var player = CreatureGameTests.mockPlayer(helper);
        var desk = StarRewards.item("maize_desk");
        var d = Furniture.get(desk);
        player.setPos(center.add(0,0,-2.6));
        player.setYRot(0);
        player.setXRot((float)Math.toDegrees(Math.atan2(player.getEyeY()-center.y,2.6)));
        var storage = Xbgd.backpack(player);
        storage.add(desk);
        int slot = storage.entries().iterator().next().slot();
        Xbgd.saveBackpack(player, storage);
        var arena = new net.minecraft.world.phys.AABB(center, center).inflate(2);
        var size = DecorationSize.of(desk);
        helper.assertTrue(size.width(0)==2 && size.width(1)==1 && size.depth(1)==2, "Desk did not rotate");
        var stone=net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        for (var p:net.minecraft.core.BlockPos.betweenClosed(floor.offset(-2,0,-2),floor.offset(2,0,2)))
            level.setBlockAndUpdate(p,stone);
        try {
            var aim=Placement.target(player,desk,1);
            var origin=d.origin(aim.point(),1);
            var end=origin.offset(d.cells().getLast().offset(1));
            level.setBlockAndUpdate(end,stone);
            helper.assertTrue(!Furniture.install(level,player,d,aim.point(),1) && level.isEmptyBlock(origin),
                    "Occupied secondary cell allowed partial installation");
            level.removeBlock(end,false);
            Placement.confirm(player,new Placement.Request(slot,aim.point(),1));
            helper.assertTrue(Xbgd.backpack(player).get(slot)==null &&
                    level.getEntitiesOfClass(GroundParcel.class,arena).isEmpty(),"Desk was not placed as blocks");
            for (int i=0;i<d.cells().size();i++) helper.assertTrue(
                    level.getBlockState(origin.offset(d.cells().get(i).offset(1)))==d.state(i,1),"Missing desk part");
            var part=level.getBlockState(end);
            ((FurnitureBlock)part.getBlock()).collect(player,end,part);
            ((FurnitureBlock)part.getBlock()).collect(player,end,part);
            long recovered=0;
            for (var e:Xbgd.backpack(player).entries()) if (e.stack().is(desk.getItem())) recovered+=e.count();
            helper.assertTrue(recovered==1 && level.isEmptyBlock(origin) && level.isEmptyBlock(end),"Desk pickup duplicated");
            var round=Furniture.get(StarRewards.item("maize_round"));
            helper.assertTrue(round.width()==2 && round.depth()==2 && Furniture.install(level,player,round,center,2),
                    "2x2 table failed");
            var start=round.origin(center,2);
            level.removeBlock(start.offset(round.cells().getLast().offset(2)),false);
            for (var cell:round.cells()) helper.assertTrue(level.isEmptyBlock(start.offset(cell.offset(2))),"Orphan table part");
        } finally {
            ParcelActions.clear(player);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void furnitureCatalogAndExplicitRecipes(GameTestHelper helper) {
        helper.assertTrue(OrchardTree.Species.PINE.material(0).equals("frost_pine_wood")
                && OrchardTree.Species.FIR.material(0).equals("fir_wood"),"Pine and fir must supply distinct woods");
        int recipes=0;
        for (var design:Furniture.all()) {
            helper.assertTrue(Furniture.get(StarRewards.item(design.id()))==design,"Missing block "+design.id());
            if (!design.needs().isEmpty()) recipes++;
            for (var n:design.needs()) helper.assertTrue(n.count()>0 && !StarRewards.item(n.id()).isEmpty(),
                    "Missing furniture ingredient "+n.id());
            for (int r=0;r<4;r++) {
                var positions=new HashSet<net.minecraft.core.BlockPos>();
                for (var part:design.cells()) positions.add(part.offset(r));
                helper.assertTrue(positions.size()==design.cells().size()
                        && positions.stream().filter(p->p.getY()==0).count()==design.width()*design.depth(),
                        "Invalid footprint "+design.id());
            }
        }
        helper.assertTrue(Furniture.all().size()==1123 && recipes==317,"Unexpected furniture or recipe count");
        var player=CreatureGameTests.mockPlayer(helper);
        try {
            var storage=Xbgd.backpack(player);
            storage.add(StarRewards.card("idea_card","暖黄木书桌"));
            var slot=storage.entries().iterator().next().slot();
            storage.add(StarRewards.item("wood_chips").copyWithCount(4));
            Xbgd.saveBackpack(player,storage);
            Furniture.craft(player,slot);
            var need=Furniture.get(StarRewards.item("maize_desk")).needs().getFirst();
            storage=Xbgd.backpack(player);
            helper.assertTrue(need.owned(storage)==4,"Partial material loss");
            storage.add(StarRewards.item("wood_chips"));
            Xbgd.saveBackpack(player,storage);
            Furniture.craft(player,slot);
            Furniture.craft(player,slot);
            storage=Xbgd.backpack(player);
            long made=0;
            for (var e:storage.entries()) if (e.stack().is(StarRewards.item("maize_desk").getItem())) made+=e.count();
            helper.assertTrue(made==1 && storage.get(slot)!=null && need.owned(storage)==0,"Wrong crafting debit");
        } finally {player.serverLevel().getServer().getPlayerList().remove(player);}
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void displayOnlyStarsDoNotDuplicateRealDrops(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = net.minecraft.world.phys.Vec3.atCenterOf(helper.absolutePos(net.minecraft.core.BlockPos.ZERO).atY(302));
        var fake = new net.minecraft.world.entity.item.ItemEntity(level, pos.x, pos.y, pos.z,
                new ItemStack(Xbgd.FLYING_STAR.get()));
        var real = new net.minecraft.world.entity.item.ItemEntity(level, pos.x, pos.y, pos.z,
                new ItemStack(Xbgd.DRIFTING_STAR.get()));
        level.addFreshEntity(fake);
        fake.makeFakeItem();
        level.addFreshEntity(real);
        helper.runAfterDelay(3, () -> {
            var drops = level.getEntitiesOfClass(GroundParcel.class, new net.minecraft.world.phys.AABB(pos,pos).inflate(3));
            boolean correct = drops.size() == 1 && drops.getFirst().display().is(Xbgd.DRIFTING_STAR.get())
                    && drops.getFirst().count() == 1;
            drops.forEach(GroundParcel::discard);
            helper.assertTrue(correct && fake.isRemoved() && real.isRemoved(), "Incorrect conversion of display or dropped star");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void starRewardsRespectSourceAndAmount(GameTestHelper helper) {
        var random = RandomSource.create(9182);
        var designs = new HashSet<String>();
        var recipes = new HashSet<String>();
        var furniture = new HashSet<net.minecraft.world.item.Item>();
        var meals = new HashSet<MealState.Meal>();
        boolean pebbles = false;
        for (int i=0; i<12000; ++i) {
            boolean drift = (i & 1) == 0;
            var reward = StarRewards.draw(drift, random);
            helper.assertTrue(reward.getCount() == 1 && GroundParcel.belongs(reward), "Invalid star reward");
            if (OrchardTree.isTimber(reward)) continue;
            if (!drift) {
                if (reward.is(Xbgd.IDEA_CARD.get())) designs.add(StarRewards.target(reward));
                else if (reward.is(Xbgd.RECIPE_CARD.get())) {
                    var id = StarRewards.target(reward);
                    helper.assertTrue(MealState.Meal.of(StarRewards.item(id)) != null, "Recipe has no dish");
                    recipes.add(id);
                } else helper.fail("Non-card in flying star");
            } else if (StarRewards.furniture(reward)) {
                furniture.add(reward.getItem());
                helper.assertTrue(DecorationSize.of(reward).scale() == 1, "Furniture has incorrect texel size");
            } else if (MealState.Meal.of(reward) != null) meals.add(MealState.Meal.of(reward));
            else if (reward.is(StarRewards.item("pebbles").getItem())) pebbles = true;
            else helper.fail("Unexpected drifting star reward");
        }
        helper.assertTrue(designs.size()>300 && !designs.contains("") && recipes.size()>150
                && furniture.size()>900 && meals.size()>150 && pebbles,
                "Incomplete star reward pools");
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void legacyStarStackIsSealedOnce(GameTestHelper helper) {
        var registry = helper.getLevel().registryAccess();
        var tag = new net.minecraft.nbt.CompoundTag();
        var items = new net.minecraft.nbt.ListTag();
        var entry = new net.minecraft.nbt.CompoundTag();
        entry.putInt("Slot", -2);
        entry.putLong("Count", 3);
        entry.put("Stack", new ItemStack(Xbgd.DRIFTING_STAR.get()).save(registry));
        items.add(entry);
        tag.put("Items", items);
        var bag = BackpackStorage.load(tag, registry);
        helper.assertTrue(bag.sealLegacyStars(), "Unopened stars were not upgraded");
        var restored = BackpackStorage.load(bag.save(registry), registry);
        helper.assertTrue(!restored.sealLegacyStars(), "Reload resealed a star");
        for (int slot=-2; slot>=-4; slot--) {
            var reward = StarRewards.preview(bag,slot);
            helper.assertTrue(!reward.isEmpty() && ItemStack.matches(reward,StarRewards.preview(restored,slot)),
                    "Reward changed after reload");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void letterRemainsPendingUntilSingleClaim(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        try {
            var bag = new BackpackStorage();
            bag.add(new ItemStack(Xbgd.FLYING_STAR.get(), 32));
            var entry = bag.entries().iterator().next();
            Xbgd.saveBackpack(player, bag);
            var first = StarRewards.contents(entry.stack());
            bag = Xbgd.backpack(player);
            helper.assertTrue(!first.isEmpty() && ItemStack.matches(first, StarRewards.preview(bag, entry.slot()))
                    && ItemStack.matches(first, StarRewards.preview(Xbgd.backpack(player), entry.slot()))
                    && bag.get(entry.slot()).count()==1 && bag.letter.isEmpty(), "Lost or rerolled a letter " + first);
            var reloaded = BackpackStorage.load(bag.save(player.registryAccess()),player.registryAccess());
            for (int slot=-2; slot>=-33; slot--) {
                var item = StarRewards.preview(bag,slot);
                helper.assertTrue(!item.isEmpty() && ItemStack.matches(item, StarRewards.preview(reloaded,slot)),
                        "Failed to preserve " + item);
            }
            StarRewards.claim(player, entry.slot());
            StarRewards.claim(player, entry.slot());
            bag = Xbgd.backpack(player);
            long count=0;
            for (var e:bag.entries()) if (ItemStack.isSameItemSameComponents(first,e.stack())) count+=e.count();
            helper.assertTrue(count==1 && bag.letter.isEmpty() && bag.get(entry.slot())==null, "Repeated claim or lost reward");
            bag.letter=StarRewards.card("recipe_card", "dish_recipe_2");
            Xbgd.saveBackpack(player,bag);
            StarRewards.claim(player, 0);
            bag=Xbgd.backpack(player);
            bag.letter=StarRewards.card("recipe_card", "dish_recipe_2");
            Xbgd.saveBackpack(player,bag);
            StarRewards.claim(player, 0);
            count=0;
            for (var e:Xbgd.backpack(player).entries())
                if (StarRewards.target(e.stack()).equals("dish_recipe_2")) count+=e.count();
            helper.assertTrue(count==(StarRewards.target(first).equals("dish_recipe_2")?3:2), "Duplicate cards lost");
        } finally {
            player.serverLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }
}
