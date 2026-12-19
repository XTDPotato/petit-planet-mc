package xbgd;

import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.CreativeTabsScreenPage;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;

import java.math.BigInteger;
import java.util.List;

@EventBusSubscriber(modid = Xbgd.ID, value = Dist.CLIENT)
public final class MealSmoke {
    private static final BigInteger STARTING_COUNT = BigInteger.valueOf(130);
    private static int stage;
    private static int ticks;
    private static Vec3 releasePosition;
    private static boolean checkedLateLock;
    private static boolean sawHoldProgress;
    private static boolean sawOpeningFade;
    private static Vec3 fleeingStart;
    private static ToolWheel.Tool[] originalWheel;
    private static int wheelTongs;
    private static int wheelAxe;
    private static java.math.BigInteger dialogStock;
    private static int wheelHand;
    private static int parcelTestX, parcelTestZ;
    private static Vec3 castCameraFocus;
    private static net.minecraft.core.BlockPos castCameraWall;
    private static int fishHookTick, fishReturnTick, redLineTick;
    private static boolean sawYellowLine, sawRedLine, sawEscapeWarning;
    private static double farthestFish;
    private static double runLaneX, previousRunZ;
    private static boolean sawCounterPull;
    private static boolean sawDistantVanillaFish, sawDistantFishHidden, sawDistantFishFallback;
    private static boolean sawFishingPickupLayer, sawRestoredPickupLayer;
    private static boolean sawTongsStow, sawRodStow;
    private static double netLaunchY;
    private static double netVerticalDrift;
    private static Vec3 netWalkStart;
    private static double netWalkDistance;

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST, receiveCanceled = true)
    public static void observeFishingHud(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Pre event) {
        if (stage != 319) return;
        if (ClientFishing.active() && !event.isCanceled())
            throw new IllegalStateException("Unrelated HUD layer visible during fishing: " + event.getName());
        if (!event.getName().equals(Xbgd.id("parcel_hint"))) return;
        sawFishingPickupLayer |= ClientFishing.active() && event.isCanceled();
        sawRestoredPickupLayer |= !ClientFishing.active() && !event.isCanceled();
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST, receiveCanceled = true)
    public static void observeFishingHighlight(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block event) {
        if(stage==319 && ClientFishing.active() && !event.isCanceled())
            throw new IllegalStateException("Vanilla block outline visible during fishing");
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST, receiveCanceled = true)
    public static void observeDistantFish(net.neoforged.neoforge.client.event.RenderLivingEvent.Pre<?, ?> event) {
        if (stage != 318 || ticks < 9 || ticks >= 49
                || !(event.getEntity() instanceof net.minecraft.world.entity.animal.Cod cod)
                || Math.abs(cod.getZ() - 14.5) > .1 || cod.isInWater()) return;
        if (ClientShowcase.holdingRod(Minecraft.getInstance().player)) {
            sawDistantFishHidden |= event.isCanceled() && !ClientFishing.showsFishShadow(cod);
            sawDistantFishFallback |= !event.isCanceled() || ClientFishing.showsFishShadow(cod);
        } else {
            sawDistantVanillaFish |= !event.isCanceled();
        }
    }

    private static void checkItemStyles(Minecraft mc) {
        var stack = new ItemStack(Xbgd.SOUP.get());
        var model = mc.getItemRenderer().getModel(stack, null, null, 0);
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        var gui = model.applyTransform(ItemDisplayContext.GUI, pose, false);
        var views = List.of(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                ItemDisplayContext.GROUND, ItemDisplayContext.NONE);
        int[] detailed = new int[views.size()];
        if (!PlanetSettings.detailedItemModels()) throw new IllegalStateException("Expected detailed item model by default");
        for (int i = 0; i < views.size(); i++) detailed[i] = itemModelQuads(model, views.get(i));

        var settings = new PlanetSettings(mc.screen);
        mc.setScreen(settings);
        pressItemStyle(settings);
        if (PlanetSettings.detailedItemModels()) throw new IllegalStateException("Could not switch to Minecraft style");
        for (int i = 0; i < views.size(); i++) {
            int classic = itemModelQuads(model, views.get(i));
            if (classic == 0 || classic >= detailed[i])
                throw new IllegalStateException("Model style did not change in " + views.get(i));
        }
        var held = model.applyTransform(ItemDisplayContext.NONE, new com.mojang.blaze3d.vertex.PoseStack(), false);
        var faces = held.getRenderPasses(stack, false).stream()
                .flatMap(pass -> pass.getQuads(null, null, net.minecraft.util.RandomSource.create(0)).stream())
                .toList();
        if (faces.size() != 13 * 6 || faces.stream().filter(MealSmoke::isTilted).count() != 7 * 6
                || faces.stream().anyMatch(face -> !face.getSprite().contents().name()
                        .equals(Xbgd.id("item/mushroom_soup_model"))))
            throw new IllegalStateException("Minecraft-style soup lost a cube, mushroom rotation or texture");
        if (gui != model.applyTransform(ItemDisplayContext.GUI, new com.mojang.blaze3d.vertex.PoseStack(), false))
            throw new IllegalStateException("Model style changed the inventory icon");
        pressItemStyle(settings);
        if (!PlanetSettings.detailedItemModels()) throw new IllegalStateException("Could not switch back to detailed style");
        settings.onClose();
        LogUtils.getLogger().info("XBGD item style smoke passed: live switching, inventory sprite, and 42 tilted faces");
    }

    private static boolean isTilted(net.minecraft.client.renderer.block.model.BakedQuad quad) {
        int[] vertices = quad.getVertices();
        int stride = vertices.length / 4;
        var origin = quadVertex(vertices, 0);
        var normal = quadVertex(vertices, stride).sub(origin).cross(quadVertex(vertices, 2 * stride).sub(origin));
        return Math.abs(normal.x) > 1e-6f && Math.abs(normal.y) > 1e-6f && Math.abs(normal.z) > 1e-6f;
    }

    private static org.joml.Vector3f quadVertex(int[] vertices, int offset) {
        return new org.joml.Vector3f(Float.intBitsToFloat(vertices[offset]),
                Float.intBitsToFloat(vertices[offset + 1]), Float.intBitsToFloat(vertices[offset + 2]));
    }

    private static void pressItemStyle(PlanetSettings settings) {
        settings.children().stream()
                .filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                        && text.getKey().equals("settings.xbgd.item_model_style"))
                .findFirst().orElseThrow().onPress();
    }

    private static int itemModelQuads(net.minecraft.client.resources.model.BakedModel inventory, ItemDisplayContext view) {
        var model = inventory.applyTransform(view, new com.mojang.blaze3d.vertex.PoseStack(), false);
        return model.getQuads(null, null, net.minecraft.util.RandomSource.create(0)).size();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (Boolean.getBoolean("xbgd.itemStyleSmoke")) {
            Minecraft mc = Minecraft.getInstance();
            if (stage < 0 || mc.screen == null || mc.getOverlay() != null) return;
            stage = -1;
            checkItemStyles(mc);
            mc.stop();
            return;
        }
        if (Boolean.getBoolean("xbgd.crabVariantSmoke")) {
            Minecraft mc = Minecraft.getInstance();
            if (stage < 0 || mc.screen == null || mc.getOverlay() != null) return;
            stage = -1;
            checkPocketMotion();
            var manager = mc.getModelManager();
            for (String part : List.of("carapace", "left_claw", "right_claw", "left_pincer", "right_pincer",
                    "left_leg_1", "left_leg_2", "left_leg_3", "left_leg_4",
                    "right_leg_1", "right_leg_2", "right_leg_3", "right_leg_4")) {
                var id = net.minecraft.client.resources.model.ModelResourceLocation.standalone(
                        Xbgd.id("item/shore_crab_v2/" + part));
                if (manager.getModel(id) == manager.getMissingModel()) throw new IllegalStateException("Missing " + id);
            }
            var stack = new ItemStack(Xbgd.SPECIMEN_V2.get());
            var model = mc.getItemRenderer().getModel(stack, null, null, 0);
            if (model == manager.getMissingModel() || !ShoreCrab.isSpecimen(stack)) {
                throw new IllegalStateException("Variant specimen is unavailable");
            }
            LogUtils.getLogger().info("XBGD crab variant smoke passed");
            mc.stop();
            return;
        }
        if (!Boolean.getBoolean("xbgd.mealSmoke") || stage < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (++ticks > 1800) {
            LogUtils.getLogger().error("XBGD meal smoke timed out at stage {}", stage);
            stage = -1;
            return;
        }
        MealState state = MealNetwork.clientState;
        var soup = MealState.Meal.MUSHROOM_SOUP;
        switch (stage) {
            case 324 -> {
                if (ticks == 5) selectTool(ToolWheel.Tool.NET);
                if (ticks == 25) {
                    if (!ClientShowcase.holdingNet(mc.player) || !mc.player.onGround())
                        throw new IllegalStateException("Expected a grounded player holding the net");
                    netLaunchY = mc.player.getY();
                    screenshot(mc, "net-first-person-idle.png");
                    mc.options.keyShift.setDown(true);
                }
                if (ticks == 31) {
                    if (!mc.player.isShiftKeyDown()) throw new IllegalStateException("Shift did not sneak with the net");
                    screenshot(mc, "net-first-person-stealth.png");
                    mc.options.keyShift.setDown(false);
                }
                if (ticks == 36 && mc.player.isShiftKeyDown()) throw new IllegalStateException("Shift sneak stuck");
                if (ticks == 34) mc.options.keyUp.setDown(true);
                if (ticks == 37) netWalkStart = mc.player.position();
                if (ticks == 40) {
                    netWalkDistance = mc.player.position().subtract(netWalkStart).horizontalDistance();
                    mc.options.keyAttack.setDown(true);
                    netInput(mc.options.keyAttack, 0);
                }
                if (ticks > 25) {
                    netVerticalDrift = Math.max(netVerticalDrift, Math.abs(mc.player.getY() - netLaunchY));
                }
                if (ticks == 48) netWalkStart = mc.player.position();
                if (ticks == 51) {
                    if (mc.player.isShiftKeyDown()) throw new IllegalStateException("Left hold forced vanilla crouch");
                    double distance = mc.player.position().subtract(netWalkStart).horizontalDistance();
                    if (!(netWalkDistance > .1 && distance > .03 && distance < netWalkDistance * .65))
                        throw new IllegalStateException("Net stealth must slow walking, not stop it: " + netWalkDistance + " -> " + distance);
                }
                if (ticks == 52) mc.options.keyAttack.setDown(false);
                if (ticks == 74) netWalkStart = mc.player.position();
                if (ticks == 77) {
                    mc.options.keyUp.setDown(false);
                    if (mc.player.position().subtract(netWalkStart).horizontalDistance() < netWalkDistance * .85)
                        throw new IllegalStateException("Net stealth slowdown stuck after release");
                }
                if (ticks == 58) screenshot(mc, "net-first-person-windup.png");
                if (ticks == 62) screenshot(mc, "net-first-person-sweep.png");
                if (ticks == 66) screenshot(mc, "net-first-person-follow-through.png");
                if (ticks == 80) {
                    if (mc.player.isShiftKeyDown()) throw new IllegalStateException("Left hold sneak stuck after release");
                    if (netVerticalDrift > .02) throw new IllegalStateException("Net sweep lifted the local player");
                    netInput(mc.options.keyUse, 1);
                }
                if (ticks == 95) {
                    if (!ClientShowcase.holdingNet(mc.player))
                        throw new IllegalStateException("Right click stowed the net");
                    for (String item : List.of("fish_tricolor_koi_spawn_egg", "bug_helena_morpho_spawn_egg")) {
                        var egg = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id(item));
                        if (!(egg instanceof net.minecraft.world.item.SpawnEggItem)
                                || !mc.player.getInventory().contains(egg.getDefaultInstance()))
                            throw new IllegalStateException("Spawn item left the vanilla inventory: " + item);
                        for (var entry : MealNetwork.clientBackpack.entries())
                            if (entry.stack().is(egg)) throw new IllegalStateException("Spawn item entered the backpack: " + item);
                    }
                    LogUtils.getLogger().info("XBGD net controls smoke passed: independent inputs, vertical drift {}, right click and spawn items", netVerticalDrift);
                    stage = -1;
                    mc.stop();
                }
            }
            case 323 -> {
                if (ticks == 5) selectTool(ToolWheel.Tool.TONGS);
                if (ticks == 25) {
                    screenshot(mc, "switch-01-tongs.png");
                    selectTool(ToolWheel.Tool.FISHING);
                }
                if (ticks > 25 && !ClientTongs.equipped(mc.player) && ClientTongs.showsTongs(mc.player)) {
                    if (ClientShowcase.holdingRod(mc.player))
                        throw new IllegalStateException("Both tools rendered while switching to the rod");
                    float lift = ClientTongs.raised(mc.player, 0);
                    if (!sawTongsStow && lift > 0 && lift < .75f) {
                        screenshot(mc, "switch-02-tongs-stow.png");
                        sawTongsStow = true;
                    }
                }
                if (ticks == 45) {
                    if (!sawTongsStow || !ClientShowcase.holdingRod(mc.player))
                        throw new IllegalStateException("Did not see tongs stow then rod draw");
                    screenshot(mc, "switch-03-rod.png");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                }
                if (ticks == 50) selectTool(ToolWheel.Tool.TONGS);
                if (ticks > 50 && !ClientShowcase.holdingRod(mc.player) && ClientShowcase.visible(mc.player)) {
                    if (ClientTongs.equipped(mc.player))
                        throw new IllegalStateException("Both tools rendered while switching to the tongs");
                    float lift = ClientShowcase.raised(mc.player, 0);
                    if (!sawRodStow && lift > 0 && lift < .75f) {
                        screenshot(mc, "switch-04-rod-stow.png");
                        sawRodStow = true;
                    }
                }
                if (ticks == 72) {
                    if (!sawRodStow || !ClientTongs.equipped(mc.player))
                        throw new IllegalStateException("Did not see rod stow then tongs draw");
                    screenshot(mc, "switch-05-tongs.png");
                    LogUtils.getLogger().info("XBGD tool switch smoke passed: tongs to rod and back");
                    stage = -1;
                    mc.stop();
                }
            }
            case 300 -> {
                if(ticks==70){
                    screenshot(mc,"market-stand.png");
                    var id=mc.player.getUUID();
                    mc.getSingleplayerServer().execute(()->{
                        var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                        Market.open(p,p.blockPosition().offset(0,0,-4),"");
                    });
                }
                if(ticks>=100 && mc.screen instanceof MarketScreen){
                    screenshot(mc,"market-quotes.png");
                    var view=((MarketScreen)mc.screen).snapshot();
                    var lot=view.lots().stream().filter(l->l.crop()==61).findFirst().orElseThrow();
                    marketExpected=view.coins()+lot.price()*9;
                    var req=new MarketRequest(view.token(),"sell","",java.util.Map.of(lot.slot(),9));
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(req);
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(req);
                    stage=301;ticks=0;
                }
            }
            case 301 -> {
                if(ticks>10 && mc.screen instanceof MarketScreen screen && screen.snapshot().coins()==marketExpected
                        && screen.snapshot().lots().isEmpty()){
                    LogUtils.getLogger().info("XBGD market smoke passed: blackboard, stock and sale");
                    stage=-1;mc.stop();
                }
            }
            case 0 -> {
                if (mc.screen != null && mc.getOverlay() == null) {
                    LogUtils.getLogger().info("XBGD meal smoke opening test world from {}", mc.screen.getClass().getName());
                    CreateWorldScreen.openFresh(mc, mc.screen);
                    advance();
                }
            }
            case 1 -> {
                if (mc.screen instanceof CreateWorldScreen screen) {
                    screen.getUiState().setName("XBGD Meal Smoke");
                    screen.getUiState().setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                    if (Boolean.getBoolean("xbgd.aquaticFieldSmoke")) screen.getUiState().setSeed("8392061");
                    var create = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                            .filter(button -> button.getMessage().getContents() instanceof
                                    net.minecraft.network.chat.contents.TranslatableContents text
                                    && text.getKey().equals("selectWorld.create")).findFirst();
                    if (create.isPresent()) {
                        create.get().onPress();
                        advance();
                    }
                }
            }
            case 2 -> {
                if (mc.player != null && mc.screen == null && ticks > 20) {
                    if (Boolean.getBoolean("xbgd.fieldPlaythrough")) {
                        FieldPlaythrough.start(mc);
                        stage = 333;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.oreSmoke")) {
                        OreSmoke.start(mc);
                        stage = 332;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.shovelSmoke")) {
                        ShovelSmoke.start(mc);
                        stage = 331;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.weedSmoke")) {
                        WeedSmoke.start(mc);
                        stage = 330;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.shoreInspectionSmoke")) {
                        ShoreInspectionSmoke.start(mc);
                        stage = 325;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.netInspectionSmoke")) {
                        NetInspectionSmoke.start(mc);
                        stage = 326;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.pouchDetailsSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        if (!mc.getLanguageManager().getSelected().equals("zh_cn"))
                            throw new IllegalStateException("Pouch details smoke must run in zh_cn");
                        command(mc, "give @s xbgd:mushroom_soup");
                        mc.setScreen(new BackpackScreen());
                        stage = 141;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.netControlsSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                        if (!mc.getLanguageManager().getSelected().equals("zh_cn"))
                            throw new IllegalStateException("Net controls smoke must run in zh_cn");
                        command(mc, "fill ~-4 199 ~-4 ~4 199 ~16 minecraft:stone");
                        command(mc, "teleport @s ~ 200 ~ 0 0");
                        command(mc, "give @s xbgd:insect_net");
                        command(mc, "give @s xbgd:fish_tricolor_koi_spawn_egg");
                        command(mc, "give @s xbgd:bug_helena_morpho_spawn_egg");
                        command(mc, "petitplanet_strength setmax @s 100 true");
                        stage = 324;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.toolSwitchSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                        if (!mc.getLanguageManager().getSelected().equals("zh_cn"))
                            throw new IllegalStateException("Tool switch smoke must run in zh_cn");
                        var server = mc.getSingleplayerServer();
                        var id = mc.player.getUUID();
                        server.execute(() -> {
                            var player = server.getPlayerList().getPlayer(id);
                            var bag = Xbgd.backpack(player);
                            bag.add(Xbgd.TONGS.get().getDefaultInstance());
                            bag.add(Xbgd.ROD.get().getDefaultInstance());
                            Xbgd.saveBackpack(player, bag);
                            Xbgd.commit(player, Xbgd.state(player));
                        });
                        stage = 323;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.creatureDensitySmoke")) {
                        CreatureDensitySmoke.start(mc);
                        stage = 327;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.aquaticFieldSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                        AquaticFieldSmoke.start(mc);
                        stage = 322;
                        ticks = 0;
                        return;
                    }
                    if(Boolean.getBoolean("xbgd.marketSmoke")){
                        var server=mc.getSingleplayerServer();
                        var id=mc.player.getUUID();
                        mc.options.pauseOnLostFocus=false;
                        server.execute(()->{
                            var p=server.getPlayerList().getPlayer(id);
                            var world=p.serverLevel();
                            var pos=p.blockPosition().above(12);
                            for(int x=-3;x<4;x++)for(int z=-2;z<7;z++)
                                world.setBlockAndUpdate(pos.offset(x,-1,z),net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState());
                            world.setDayTime(6000);
                            world.setBlockAndUpdate(pos,MarketStand.BLOCK.get().defaultBlockState());
                            MarketStand.BLOCK.get().setPlacedBy(world,pos,world.getBlockState(pos),p,new ItemStack(MarketStand.ITEM.get()));
                            var data=MarketData.get(world,id);
                            data.record(0,48,true,world);data.record(12,2,true,world);
                            world.setDayTime(30000);
                            var sign=(MarketStand.Sign)world.getBlockEntity(pos);
                            sign.refresh(world);
                            if(!id.equals(sign.owner)||sign.quote.prices()[0]>=sign.quote.previous()[0]||sign.quote.prices()[12]<=sign.quote.previous()[12])
                                throw new IllegalStateException("Market ownership or supply calculation failed");
                            for(int part=0;part<9;part++){
                                var cell=world.getBlockState(pos.offset(part%3-1,part/3,0));
                                if(!cell.is(MarketStand.BLOCK.get()) || cell.getValue(MarketStand.PART)!=part)
                                    throw new IllegalStateException("Missing market cell "+part);
                            }
                            p.connection.teleport(pos.getX()+.5,pos.getY(),pos.getZ()+4.6,180,2);
                            var stack=PlantCatalog.variant(12,1);stack.setCount(9);
                            MarketData.stamp(stack,MarketData.day(MarketData.now()));
                            Xbgd.store(p,Xbgd.state(p),List.of(stack));
                        });
                        stage=300;ticks=0;return;
                    }
                    if (Boolean.getBoolean("xbgd.plantSmoke")) {
                        mc.options.pauseOnLostFocus=false;
                        command(mc,"fill ~-5 199 ~-5 ~5 199 ~5 minecraft:sandstone");
                        command(mc,"tp @s ~ 200 ~ 0 30");
                        stage=211;ticks=0;return;
                    }
                    if (Boolean.getBoolean("xbgd.pickupRangeSmoke")) {
                        mc.options.pauseOnLostFocus=false;
                        command(mc,"fill ~-3 199 ~-3 ~3 199 ~3 minecraft:sandstone");
                        command(mc,"tp @s ~ 200 ~");
                        var mod=net.neoforged.fml.ModList.get().getModContainerById(Xbgd.ID).orElseThrow();
                        var factory=mod.getCustomExtension(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class).orElseThrow();
                        mc.setScreen(factory.createScreen(mod,null));
                        stage=210;
                        ticks=0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.placementSmoke")) {
                        mc.options.pauseOnLostFocus=false;
                        var server=mc.getSingleplayerServer();
                        var id=mc.player.getUUID();
                        server.execute(() -> {
                            var player=server.getPlayerList().getPlayer(id);
                            var level=player.serverLevel();
                            level.getChunk(0,0);
                            for(int x=0;x<=10;x++) for(int z=0;z<=10;z++) {
                                level.setBlockAndUpdate(new net.minecraft.core.BlockPos(x,179,z),
                                        net.minecraft.world.level.block.Blocks.SANDSTONE.defaultBlockState());
                            }
                            player.connection.teleport(5,180,3,0,37);
                            Xbgd.store(player,Xbgd.state(player),List.of(new ItemStack(Xbgd.MANGO.get(),4)));
                        });
                        command(mc,"time set noon");
                        ticks=0; stage=181; return;
                    }
                    if (Boolean.getBoolean("xbgd.strengthCommandSmoke")) {
                        stage = 179;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.emptyPouchSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        for (int i = 0; i < MealState.SLOT_COUNT; i++) MealNetwork.send(MealNetwork.Action.REMOVE, i);
                        stage = 178;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.fruitParcelSmoke")) {
                        mc.options.pauseOnLostFocus=false;
                        command(mc,"fill ~-5 179 ~-5 ~5 179 ~5 minecraft:sandstone");
                        command(mc,"tp @s ~ 180 ~ 0 30");
                        stage=177;ticks=0;return;
                    }
                    if (Boolean.getBoolean("xbgd.storySmoke")) {
                        mc.options.pauseOnLostFocus=false;
                        command(mc,"fill ~-5 179 ~-5 ~5 179 ~5 minecraft:sandstone");
                        command(mc,"tp @s ~ 180 ~ 0 2");
                        command(mc,"summon minecraft:villager ~ ~ ~3 {NoAI:1b,Tags:[\"dialog_test\"]}");
                        command(mc,"petitplanet_affinity @e[tag=dialog_test] show 63");
                        command(mc,"petitplanet_dialogv1 editor smoke_story");
                        ticks=0;stage=176;return;
                    }
                    if (Boolean.getBoolean("xbgd.dialogSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                        mc.options.hideGui = false;
                        command(mc, "time set noon");
                        var server = mc.getSingleplayerServer();
                        var id = mc.player.getUUID();
                        server.execute(() -> {
                            var player = server.getPlayerList().getPlayer(id);
                            var meals = Xbgd.state(player);
                            meals.restore(30);
                            meals.add(soup, 2);
                            Xbgd.commit(player, meals);
                        });
                        ticks = 0;
                        stage = 160;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.lastStrengthSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        command(mc, "give @s xbgd:sea_tongs");
                        command(mc, "fill ~-3 179 ~-3 ~3 179 ~3 minecraft:sandstone");
                        command(mc, "tp @s ~ 180 ~ 0 37.8");
                        command(mc, "summon xbgd:shore_crab ~-0.39 ~ ~1.75 {NoAI:1b,size:1425}");
                        var server = mc.getSingleplayerServer();
                        var id = mc.player.getUUID();
                        server.execute(() -> {
                            var player = server.getPlayerList().getPlayer(id);
                            var meals = Xbgd.state(player);
                            meals.restore(1);
                            Xbgd.commit(player, meals);
                        });
                        stage = 12;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.foodCategoriesSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        command(mc, "gamerule sendCommandFeedback false");
                        command(mc, "time set noon");
                        ClientBackpack.switchTo(false);
                        stage=146;
                        ticks=0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.specimenViewSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        command(mc, "time set noon");
                        command(mc, "item replace entity @s inventory.0 with xbgd:shore_crab_specimen[minecraft:custom_data={size:1425}]");
                        stage = 145;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.landCreatureSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        command(mc, "gamerule sendCommandFeedback false");
                        command(mc, "time set noon");
                        command(mc, "fill ~-6 179 ~-6 ~6 179 ~6 minecraft:grass_block");
                        command(mc, "tp @s ~ 180 ~ 0 15");
                        stage = 182;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.coinSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        mc.setScreen(new BackpackScreen());
                        stage = 144;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.foodArtSmoke")) {
                        mc.options.pauseOnLostFocus = false;
                        command(mc,"gamerule sendCommandFeedback false");
                        command(mc,"time set noon");
                        command(mc,"fill ~-6 179 ~-6 ~6 179 ~6 minecraft:sandstone");
                        command(mc,"tp @s ~ 180 ~ 0 10");
                        var server=mc.getSingleplayerServer();
                        var id=mc.player.getUUID();
                        server.execute(() -> {
                            var player=server.getPlayerList().getPlayer(id);
                            var meals=Xbgd.state(player);
                            if (Boolean.getBoolean("xbgd.treeSidebarSmoke")) {
                                var pine = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id("plant_101"));
                                Xbgd.store(player, meals, List.of(new ItemStack(pine)));
                                Xbgd.commit(player, meals);
                                return;
                            }
                            for (var meal:MealState.Meal.values()) {
                                if (Boolean.getBoolean("xbgd.foodDetailsSmoke")) {
                                    meals.subtract(meal, meals.count(meal).intValueExact());
                                    if (meal.id.equals("dish_recipe_122")) meals.add(meal, 1);
                                } else if (Boolean.getBoolean("xbgd.soupArtSmoke")) {
                                    meals.subtract(meal,64);
                                    if (meal == soup) meals.add(meal,2);
                                } else if (Boolean.getBoolean("xbgd.detailCompare")) {
                                    meals.subtract(meal,64);
                                    if (meal.id.equals("dish_recipe_48") || meal.id.equals("dish_recipe_68")) meals.add(meal,1);
                                } else meals.add(meal,64);
                            }
                            Xbgd.commit(player,meals);
                        });
                        stage=140;
                        ticks=0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.parcelSmoke")) {
                        command(mc, "gamerule sendCommandFeedback false");
                        command(mc, "time set noon");
                        command(mc, "weather clear");
                        parcelTestX = mc.player.blockPosition().getX();
                        parcelTestZ = mc.player.blockPosition().getZ();
                        command(mc, "fill ~-8 199 ~-8 ~8 199 ~8 minecraft:smooth_sandstone");
                        command(mc, "tp @s " + (parcelTestX+.5) + " 200 " + (parcelTestZ-2.3) + " 0 22");
                        var ids = List.of("xbgd:shore_crab_specimen", "xbgd:sea_tongs", "xbgd:caught_cod");
                        for (int i = 0; i < ids.size(); i++) {
                            command(mc, "summon xbgd:ground_parcel " + (parcelTestX+i-1+.34) + " 200 " + (parcelTestZ+1.17) + " {Rotation:[17f,0f],Items:[{id:\""
                                    + ids.get(i) + "\",count:1}]}");
                        }
                        mc.options.hideGui = true;
                        stage = 130;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.emptyWheelSmoke")) {
                        command(mc, "item replace entity @s hotbar.0 with minecraft:iron_pickaxe");
                        mc.player.getInventory().selected = 0;
                        stage = 113;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.shoreSmoke")) {
                        command(mc, "fill ~-9 179 ~-9 ~9 179 ~9 minecraft:sandstone");
                        command(mc, "tp @s ~ 180 ~ 0 25");
                        command(mc, "give @s xbgd:mushroom_soup 1");
                        command(mc, "give @s xbgd:sea_tongs");
                        stage = 112;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.catalogSmoke")) {
                        command(mc, "fill ~-4 179 ~-4 ~4 179 ~4 minecraft:smooth_sandstone");
                        command(mc, "tp @s ~ 180 ~ 0 25");
                        stage = 101;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.backpackSmoke")) {
                        command(mc, "gamerule sendCommandFeedback false");
                        command(mc, "fill ~-4 179 ~-4 ~4 179 ~4 minecraft:smooth_sandstone");
                        command(mc, "tp @s ~ 180 ~ 0 24");
                        command(mc, "item replace entity @s inventory.0 with xbgd:shore_crab_specimen[minecraft:custom_data={size:1425,xbgd_sale_price:5}]");
                        command(mc, "item replace entity @s inventory.1 with xbgd:shore_crab_specimen[minecraft:custom_data={size:1750,xbgd_sale_price:10}]");
                        command(mc, "give @s xbgd:mushroom_soup 130");
                        ClientBackpack.switchTo(true);
                        mc.setScreen(null);
                        stage = 31;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.fishingSmoke")) {
                        if (Boolean.getBoolean("xbgd.goldFishSmoke")) {
                            mc.options.pauseOnLostFocus = false;
                            stage = 328;
                            ticks = 0;
                            return;
                        }
                        if (Boolean.getBoolean("xbgd.aquaticSmoke")) {
                            mc.options.pauseOnLostFocus=false;
                            command(mc, "give @s xbgd:fish_red_moon_snakehead[minecraft:custom_data={size:3030}] 2");
                            command(mc, "give @s xbgd:fish_red_moon_snakehead[minecraft:custom_data={size:3130}]");
                            command(mc, "give @s xbgd:fish_tricolor_koi[minecraft:custom_data={size:3600}]");
                            command(mc, "give @s xbgd:shore_crab_specimen");
                            stage=317;ticks=0;return;
                        }
                        mc.options.pauseOnLostFocus=false;
                        command(mc,"gamerule sendCommandFeedback false");
                        command(mc,"time set noon");
                        command(mc,"tp @s 0.5 180 0.5 0 25");
                        command(mc,"give @s xbgd:fishing_rod");
                        stage=313;ticks=0;return;
                    }
                    if (Boolean.getBoolean("xbgd.wheelSmoke")) {
                        command(mc, "item replace entity @s hotbar.0 with xbgd:sea_tongs");
                        command(mc, "item replace entity @s inventory.5 with minecraft:iron_axe");
                        mc.player.getInventory().selected = 0;
                        stage = 24;
                        ticks = 0;
                        return;
                    }
                    checkItemViews(mc);
                    checkCreativeTab(mc);
                    checkScrollPhysics();
                    checkStorageGrid();
                    checkPocketMotion();
                    checkStrengthHudMotion();
                    mc.player.getInventory().selected = 8;
                    command(mc, "gamerule sendCommandFeedback false");
                    command(mc, "give @s xbgd:mushroom_soup 130");
                    command(mc, "item replace entity @s hotbar.0 with xbgd:sea_tongs");
                    advance();
                }
            }
            case 3 -> {
                if (state.count(soup).equals(STARTING_COUNT)
                        && ToolWheel.Tool.TONGS.find(mc.player) < -1) {
                    mc.player.getInventory().selected = 0;
                    ToolWheel.equip(ToolWheel.Tool.TONGS);
                    stage = 41;
                    ticks = 0;
                }
            }
            case 41 -> {
                if (ticks == 4 && ClientMeals.hudOpacity(net.minecraft.Util.getMillis()) != 0)
                    throw new IllegalStateException("Equipping a tool showed the strength HUD");
                if (ticks == 12) command(mc, "petitplanet_strength add @s 1");
                if (ticks == 19) command(mc, "petitplanet_strength remove @s 1");
                if (ticks == 24) {
                    if (state.strength() != 0 || ClientMeals.hudOpacity(net.minecraft.Util.getMillis()) < .5f)
                        throw new IllegalStateException("Spending strength did not show the HUD");
                    screenshot(mc, "strength-empty-tool-hint.png");
                }
                if (ticks > 24 && ClientMeals.hudOpacity(net.minecraft.Util.getMillis()) < 0.85f) {
                    screenshot(mc, "strength-idle-shrink.png");
                    advance();
                }
                if (ticks > 140) throw new IllegalStateException("Strength HUD did not fade after strength changed");
            }
            case 42 -> {
                if (ticks == 8 && ClientMeals.hudOpacity(net.minecraft.Util.getMillis()) == 0) {
                    screenshot(mc, "strength-idle-hidden.png");
                    mc.player.getInventory().selected = 8;
                    mealKey(true);
                }
                if (ticks == 24) {
                    mealKey(false);
                    if (mc.screen != null || ClientMeals.holdProgress(net.minecraft.Util.getMillis()) != 0)
                        throw new IllegalStateException("Hidden strength HUD accepted a long press");
                    command(mc, "petitplanet_strength add @s 1");
                }
                if (ticks == 30) {
                    mealKey(true);
                    stage = 4;
                    ticks = 0;
                }
            }
            case 4 -> {
                if (!sawHoldProgress && mc.screen == null
                        && ClientMeals.holdProgress(net.minecraft.Util.getMillis()) > 0) {
                    sawHoldProgress = true;
                    screenshot(mc, "meal-hold-progress.png");
                }
                if (!sawOpeningFade && mc.screen instanceof MealScreen screen) {
                    float opacity = screen.opacity(net.minecraft.Util.getMillis());
                    if (opacity > 0.2f && opacity < 0.85f) {
                        sawOpeningFade = true;
                        screenshot(mc, "meal-bag-opening.png");
                    }
                }
                if (mc.screen instanceof MealScreen screen && ticks > 9) {
                    if (!sawHoldProgress) throw new IllegalStateException("Long press did not display progress before opening");
                    mealKey(false);
                    if (ticks < 23) return;
                    int panelWidth = screen.panelWidth();
                    int half = (panelWidth - 34) / 8;
                    int x = screen.width - panelWidth + 6 + half;
                    int y = 30 + half;
                    if (screen.mouseClicked(x, y, 0)) {
                        screen.mouseDragged(x, y + 21, 0, 0, 21);
                        screen.mouseReleased(x, y + 21, 0);
                        advance();
                    }
                }
            }
            case 5 -> {
                if (mc.screen instanceof MealScreen screen && ticks == 15) {
                    if (state.carries(soup)) throw new IllegalStateException("Dragging a meal selected it");
                    if (pouchField(screen, "selected") != null) throw new IllegalStateException("Dragging opened meal details");
                    tap(screen, screen.width - screen.panelWidth() + 6 + (screen.panelWidth()-34)/8, 28+screen.stride()/2);
                }
                if (mc.screen instanceof MealScreen screen && state.carries(soup) && ticks > 5) {
                    screenshot(mc, "meal-bag-expanded.png");
                    screen.mouseClicked(25, screen.height - 26, 0);
                    advance();
                }
            }
            case 6 -> {
                if (mc.screen instanceof MealScreen screen && ticks > 7) {
                    screenshot(mc, "meal-bag-collapsed.png");
                    screen.mouseClicked(25, screen.height - 26, 0);
                    advance();
                }
            }
            case 7 -> {
                if (mc.screen instanceof MealScreen screen && ticks > 7) {
                    tap(screen, screen.width - screen.panelWidth() + 6 + (screen.panelWidth()-34)/8, 28+screen.stride()/2);
                    advance();
                }
            }
            case 8 -> {
                if (mc.screen instanceof MealScreen screen && ticks == 12 && !state.carries(soup)) {
                    if (!state.count(soup).equals(STARTING_COUNT)) throw new IllegalStateException("Uncarry changed stock");
                    tap(screen, screen.width - screen.panelWidth() + 6 + (screen.panelWidth()-34)/8, 28+screen.stride()/2);
                }
                if (mc.screen instanceof MealScreen screen && ticks == 22) {
                    advance();
                }
            }
            case 9 -> {
                if (mc.screen instanceof MealScreen screen && state.carries(soup)) {
                    screenshot(mc, "meal-bag-details.png");
                    screen.mouseClicked(5, 15, 0);
                    if (mc.screen != screen) throw new IllegalStateException("Background close skipped the animation");
                    advance();
                }
            }
            case 10 -> {
                if (ticks == 2 && mc.screen instanceof MealScreen screen) {
                    float opacity = screen.opacity(net.minecraft.Util.getMillis());
                    if (opacity > 0 && opacity < 1) screenshot(mc, "meal-bag-closing.png");
                }
                if (mc.screen == null) {
                    command(mc, "petitplanet_strength remove @s 1");
                    advance();
                }
            }
            case 11 -> {
                if (ticks == 27) mealKey(true);
                if (ticks == 30) mealKey(false);
                if (ticks == 34) screenshot(mc, "strength-counting.png");
                if (state.strength() == 30 && state.count(soup).intValueExact() == 129 && ticks > 60) {
                    screenshot(mc, "strength-30.png");
                    command(mc, "fill ~-7 179 ~-9 ~7 179 ~9 minecraft:sandstone");
                    command(mc, "tp @s ~ 180 ~ 0 37.8");
                    var server = mc.getSingleplayerServer();
                    var playerId = mc.player.getUUID();
                    server.execute(() -> ShoreInspection.record(
                            server.getPlayerList().getPlayer(playerId).getPersistentData(), null));
                    command(mc, "summon xbgd:shore_crab ~-0.15 ~ ~1.9 {NoAI:1b,size:1425}");
                    advance();
                }
            }
            case 325 -> ShoreInspectionSmoke.tick(mc);
            case 326 -> NetInspectionSmoke.tick(mc);
            case 330 -> WeedSmoke.tick(mc);
            case 331 -> ShovelSmoke.tick(mc);
            case 332 -> OreSmoke.tick(mc);
            case 333 -> FieldPlaythrough.tick(mc, ticks);
            case 327 -> CreatureDensitySmoke.tick(mc, ticks);
            case 12 -> {
                if (mc.player != null && ticks > 12) {
                    List<ShoreCrab> crabs = mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6));
                    if (crabs.isEmpty()) return;
                    if (ClientTongs.equipped(mc.player)) throw new IllegalStateException("Tongs should be stowed");
                    if (!ToolWheel.equip(ToolWheel.Tool.TONGS)) throw new IllegalStateException("Tongs unavailable");
                    stage = 19;
                    ticks = 0;
                }
            }
            case 19 -> {
                if (ticks == 3) {
                    float raised = ClientTongs.raised(mc.player, 0);
                    if (raised <= 0 || raised >= 1) throw new IllegalStateException("Tongs skipped the equip animation");
                    screenshot(mc, "tongs-switch-in.png");
                }
                if (ticks == 9) {
                    if (ClientTongs.raised(mc.player, 0) != 1) throw new IllegalStateException("Tongs did not finish equipping");
                    var crabs = mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6));
                    if (crabs.size() != 1 || !ClientTongs.showsCatchHint(crabs.getFirst())) {
                        throw new IllegalStateException("The catchable crab has no hint");
                    }
                    if (Boolean.getBoolean("xbgd.lastStrengthSmoke")) {
                        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult)
                            throw new IllegalStateException("The off-crosshair test was aiming directly at an entity");
                        screenshot(mc, "tongs-off-crosshair-hint.png");
                    }
                    screenshot(mc, "tongs-first-idle.png");
                    screenshot(mc, "tongs-catch-hint.png");
                    attackKey(mc, true);
                    stage = 13;
                    ticks = 0;
                }
            }
            case 13 -> {
                if (ticks == 6) {
                    screenshot(mc, "tongs-first-ready.png");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    command(mc, "tp @s ~ ~ ~ 0 0");
                }
                if (ticks == 13) {
                    screenshot(mc, "tongs-third-ready.png");
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    command(mc, "tp @s ~ ~ ~ 0 37.8");
                }
                if (ticks > 19 && Math.abs(mc.player.getXRot() - 37.8) < 0.01) {
                    attackKey(mc, false);
                    advance();
                }
            }
            case 14 -> {
                if (Boolean.getBoolean("xbgd.lastStrengthSmoke")) {
                    if (ticks == 15 && (state.canCatch() || !ClientExhaustion.active(mc.player, 0)))
                        throw new IllegalStateException("Last-point catch did not trigger exhaustion");
                    if (ticks == TongsMotion.SUCCESS_TICKS + 8) {
                        if (state.strength() != 0 || nearbyCrab(mc) != null || !storedSizes().equals(List.of(1425)))
                            throw new IllegalStateException("Last-point catch did not bank exactly one specimen");
                        LogUtils.getLogger().info("XBGD last-point catch passed");
                        mc.stop();
                    }
                    return;
                }
                if (ticks == 2) {
                    if (!ClientTongs.movementLocked(mc.player)) throw new IllegalStateException("Release did not lock movement");
                    releasePosition = mc.player.position();
                    mc.options.keyUp.setDown(true);
                    mc.options.keyJump.setDown(true);
                }
                if (ticks == 13) screenshot(mc, "tongs-first-caught.png");
                if (ticks == 30) screenshot(mc, "tongs-first-handoff.png");
                if (ticks == 32) screenshot(mc, "tongs-first-pocket.png");
                if (ticks == 33) {
                    mc.player.setXRot(0);
                    mc.player.xRotO = 0;
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                }
                if (ticks == 34) screenshot(mc, "tongs-third-pocket.png");
                if (ticks == 38) {
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    mc.player.setXRot(37.8f);
                    mc.player.xRotO = 37.8f;
                }
                if (ticks >= 3 && ClientTongs.movementLocked(mc.player)) {
                    if (mc.player.position().distanceTo(releasePosition) > 0.025) {
                        throw new IllegalStateException("Walking or jumping moved the player during recovery at tick "
                                + ticks + ": " + mc.player.position().subtract(releasePosition));
                    }
                    if (ticks > TongsMotion.MISS_TICKS + 3) checkedLateLock = true;
                }
                if (state.strength() == 28 && ticks > TongsMotion.SUCCESS_TICKS + 4) {
                    mc.options.keyUp.setDown(false);
                    mc.options.keyJump.setDown(false);
                    if (ClientTongs.movementLocked(mc.player) || !checkedLateLock
                            || mc.player.position().distanceTo(releasePosition) < 0.1) {
                        throw new IllegalStateException("Success recovery did not remain locked and resume movement");
                    }
                    if (!storedSizes().equals(List.of(1425)) || mc.player.getInventory().items.stream().anyMatch(GroundParcel::belongs)) {
                        throw new IllegalStateException("Capture did not store the specimen exclusively in the backpack");
                    }
                    if (!mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6)).isEmpty()) {
                        throw new IllegalStateException("Captured crab remains in the world");
                    }
                    screenshot(mc, "strength-28.png");
                    command(mc, "fill ~-2 180 ~1 ~1 181 ~1 minecraft:sandstone");
                    command(mc, "summon xbgd:shore_crab ~-0.15 180 ~1.9 {NoAI:1b}");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    attackKey(mc, true);
                    advance();
                }
            }
            case 15 -> {
                if (ticks == 1) attackKey(mc, false);
                if (ticks == 5 && !ClientTongs.movementLocked(mc.player)) {
                    throw new IllegalStateException("A quick empty catch did not lock movement");
                }
                if (ticks == 3) attackKey(mc, true);
                if (ticks == 15 && !ClientTongs.movementLocked(mc.player)) {
                    throw new IllegalStateException("Empty catch unlocked before recovery ended");
                }
                if (ticks >= 26 && ClientTongs.movementLocked(mc.player)) {
                    throw new IllegalStateException("The second click restarted the catch");
                }
                if (ticks >= 33) {
                    attackKey(mc, false);
                    if (ClientTongs.movementLocked(mc.player) || state.strength() != 28) {
                        throw new IllegalStateException("Blocked catch did not unlock or incorrectly spent strength");
                    }
                    var crabs = mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6));
                    if (crabs.size() != 1 || ClientTongs.showsCatchHint(crabs.getFirst())) {
                        throw new IllegalStateException("Crab behind the wall did not remain in the world");
                    }
                    command(mc, "kill @e[type=xbgd:shore_crab,distance=..6]");
                    command(mc, "fill ~-2 180 ~1 ~1 181 ~2 minecraft:air");
                    command(mc, "tp @s ~ 180 ~ 0 24.1");
                    command(mc, "summon xbgd:shore_crab ~ 180 ~3.3 {NoAI:1b}");
                    stage = 20;
                    ticks = 0;
                }
            }
            case 20, 21 -> {
                if (ticks == 8) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || ClientTongs.showsCatchHint(crab) || ShoreCapture.findTarget(mc.player) != null) {
                        throw new IllegalStateException("Out-of-range crab was marked as catchable at stage " + stage);
                    }
                    attackKey(mc, true);
                }
                if (ticks == 14) attackKey(mc, false);
                if (ticks == 36) {
                    if (nearbyCrab(mc) == null || state.strength() != 28) {
                        throw new IllegalStateException("Out-of-range crab was captured at stage " + stage);
                    }
                    command(mc, "kill @e[type=xbgd:shore_crab,distance=..6]");
                    if (stage == 20) {
                        command(mc, "tp @s ~ 180 ~ 0 37.8");
                        command(mc, "summon xbgd:shore_crab ~-0.7 180 ~1.9 {NoAI:1b}");
                    } else {
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        command(mc, "tp @s ~ 180 ~ 0 18");
                        command(mc, "summon xbgd:shore_crab ~ 180 ~4.5 {size:1425}");
                    }
                    advance();
                }
            }
            case 22 -> {
                if (ticks < 24) return;
                ShoreCrab crab = nearbyCrab(mc);
                if (crab == null) return;
                if (crab.isFleeing()) throw new IllegalStateException("Crab fled before the player approached");
                screenshot(mc, "shore-crab-idle.png");
                mc.options.keyShift.setDown(true);
                stage = 43;
                ticks = 0;
            }
            case 43 -> {
                if (ticks == 7) command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1,distance=..8] run tp @s ~ ~ ~-1.9 0 33");
                if (ticks >= 12) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || !mc.player.isShiftKeyDown() || crab.isFleeing() || crab.distanceTo(mc.player) >= 3) {
                        throw new IllegalStateException("Sneaking inside the flee radius did not keep the crab calm");
                    }
                    if (ticks == 25) {
                        fleeingStart = crab.position();
                        mc.options.keyShift.setDown(false);
                        stage = 23;
                        ticks = 0;
                    }
                }
            }
            case 23 -> {
                ShoreCrab crab = nearbyCrab(mc);
                if (ticks <= 15 && crab != null && crab.isFleeing())
                    throw new IllegalStateException("A stationary player startled the crab");
                if (ticks == 16)
                    command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1,distance=..8] run tp @s ~ ~ ~-3.2 0 25");
                if (ticks > 21 && ticks < 32) command(mc, "tp @s ~ ~ ~0.30");
                if (crab != null && crab.isFleeing() && crab.walkAnimation.speed() > 0.45f
                        && crab.position().distanceTo(fleeingStart) > 0.4
                        && crab.distanceTo(mc.player) > fleeingStart.distanceTo(mc.player.position()) + 0.2) {
                    screenshot(mc, "shore-crab-flee.png");
                    attackKey(mc, true);
                    stage = 44;
                    ticks = 0;
                }
                if (ticks > 50) throw new IllegalStateException("Approaching the crab did not trigger the running gait");
            }
            case 44 -> {
                if (ticks == 12) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || crab.isFleeing() || mc.player.isShiftKeyDown()) {
                        throw new IllegalStateException("Readying tongs did not calm the fleeing crab");
                    }
                    command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1,distance=..8] run tp @s ~ ~ ~-1.75 0 39");
                }
                if (ticks >= 15) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || crab.isFleeing() || crab.distanceTo(mc.player) >= 3) {
                        throw new IllegalStateException("Crab fled during the tongs approach");
                    }
                    if (ShoreCapture.findTarget(mc.player) == crab) {
                        attackKey(mc, false);
                        advance();
                    } else if (ticks == 22) {
                        throw new IllegalStateException("Crab was outside the tongs aim");
                    }
                }
            }
            case 45 -> {
                if (ticks > 42 && state.strength() == 26) {
                    if (nearbyCrab(mc) != null) throw new IllegalStateException("The quiet catch left the live crab behind");
                    mc.player.getInventory().selected = (mc.player.getInventory().selected + 2) % 9;
                    command(mc, "give @s xbgd:mushroom_soup 3");
                    stage = 16;
                    ticks = 0;
                }
                if (ticks > 60) throw new IllegalStateException("Releasing the tongs did not capture the crab");
            }
            case 16 -> {
                if (ticks == 3) {
                    float raised = ClientTongs.raised(mc.player, 0);
                    if (raised <= 0 || raised >= 1) throw new IllegalStateException("Tongs skipped the holster animation");
                    screenshot(mc, "tongs-switch-out.png");
                }
                if (state.count(soup).intValueExact() == 132 && ticks > 10) {
                    if (ClientTongs.showsTongs(mc.player)) throw new IllegalStateException("Holster animation did not end");
                    for (int index = 0; index < mc.player.getInventory().getContainerSize(); index++) {
                        if (mc.player.getInventory().getItem(index).is(Xbgd.SOUP.get())) {
                            throw new IllegalStateException("Soup remains in the vanilla inventory");
                        }
                    }
                    command(mc, "kill @s");
                    advance();
                }
            }
            case 17 -> {
                if (mc.player != null && !mc.player.isAlive() && ticks > 22) {
                    mc.player.respawn();
                    mc.setScreen(null);
                    advance();
                }
            }
            case 18 -> {
                if (mc.player != null && mc.player.isAlive() && ticks > 20) {
                    if (state.strength() != 26 || state.count(soup).intValueExact() != 132 || !state.carries(soup)) {
                        throw new IllegalStateException("Meal stock, carried slots or strength did not survive death");
                    }
                    command(mc, "item replace entity @s hotbar.0 with xbgd:sea_tongs");
                    command(mc, "item replace entity @s inventory.5 with minecraft:iron_axe");
                    mc.player.getInventory().selected = 0;
                    stage = 24;
                    ticks = 0;
                }
            }
            case 24 -> {
                if (ticks == 4 && !ToolWheel.equip(ToolWheel.Tool.TONGS)) throw new IllegalStateException("Missing backpack tool");
                if (ticks == 10) {
                    if (!ClientTongs.equipped(mc.player)) throw new IllegalStateException("Missing test tool");
                    screenshot(mc, "tool-wheel-hud.png");
                    originalWheel = ToolWheel.order();
                    wheelTongs = wheelIndex(ToolWheel.Tool.TONGS);
                    wheelAxe = wheelIndex(ToolWheel.Tool.AXE);
                    wheelHand = wheelIndex(ToolWheel.Tool.HAND);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    if (mc.screen instanceof ToolWheelScreen wheel) {
                        int net = wheelIndex(ToolWheel.Tool.NET);
                        if (wheel.tool(net) != ToolWheel.Tool.EMPTY || wheel.tool(wheelAxe) != ToolWheel.Tool.AXE)
                            throw new IllegalStateException("Wheel availability did not match owned tools");
                    }
                    if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Tab did not open the tool wheel");
                    long openingSample = net.minecraft.Util.getMillis() + 90;
                    if (wheel.scale(0, openingSample) <= wheel.scale(4, openingSample)
                            || wheel.scale(1, openingSample) != wheel.scale(5, openingSample)) {
                        throw new IllegalStateException("Wheel buttons did not open in staggered opposite pairs");
                    }
                    advance();
                }
            }
            case 25 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Tool wheel closed early");
                if (ticks == 2) screenshot(mc, "tool-wheel-opening.png");
                if (ticks == 8) {
                    if (wheel.slotAt(wheel.slotX(wheelTongs), wheel.slotY(wheelTongs)) != wheelTongs) {
                        throw new IllegalStateException("Wheel hit testing is misaligned");
                    }
                    wheelCursor(mc, wheel, wheelTongs);
                }
                if (ticks == 14) screenshot(mc, "tool-wheel-hover.png");
                if (ticks == 18) wheel.mouseClicked(wheel.slotX(wheelTongs), wheel.slotY(wheelTongs), 0);
                if (ticks == 26) {
                    wheelCursor(mc, wheel, wheelAxe);
                    wheel.mouseDragged(wheel.slotX(wheelAxe), wheel.slotY(wheelAxe), 0, 0, 0);
                }
                if (ticks == 29) {
                    screenshot(mc, "tool-wheel-drag.png");
                    wheel.mouseReleased(wheel.slotX(wheelAxe), wheel.slotY(wheelAxe), 0);
                    if (wheel.tool(wheelAxe) != ToolWheel.Tool.TONGS || wheel.tool(wheelTongs) != ToolWheel.Tool.AXE
                            || ToolWheel.order()[wheelAxe] != ToolWheel.Tool.TONGS) {
                        throw new IllegalStateException("Dragging did not swap the tool positions");
                    }
                }
                if (ticks == 38) {
                    screenshot(mc, "tool-wheel-reordered.png");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    if (!wheel.isClosing() || mc.screen != wheel) throw new IllegalStateException("Tab release skipped closing motion");
                    long closingSample = net.minecraft.Util.getMillis() + 50;
                    if (wheel.scale(0, closingSample) <= wheel.scale(4, closingSample)
                            || wheel.scale(4, closingSample) != wheel.scale(8, closingSample)) {
                        throw new IllegalStateException("Wheel buttons did not close in reverse staggered pairs");
                    }
                    advance();
                }
            }
            case 26 -> {
                if (ticks == 2 && mc.screen instanceof ToolWheelScreen wheel && wheel.opacity(net.minecraft.Util.getMillis()) < 1) {
                    screenshot(mc, "tool-wheel-closing.png");
                }
                if (ticks >= 8 && mc.screen == null) {
                    if (!ClientTongs.equipped(mc.player)) throw new IllegalStateException("Reordering selected another tool");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    advance();
                }
            }
            case 27 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel) || wheel.isClosing()) {
                    throw new IllegalStateException("A quick Tab tap did not leave the wheel open");
                }
                if (ticks == 8) {
                    double farX = wheelX(wheel, wheelTongs, 2.5);
                    double farY = wheelY(wheel, wheelTongs, 2.5);
                    wheel.mouseMoved(farX, farY);
                    if (wheel.hoveredSlot() != wheelTongs) throw new IllegalStateException("Tap mode missed the outer sector");
                    wheel.mouseClicked(farX, farY, 0);
                    wheel.mouseReleased(wheelX(wheel, wheelHand, 2.5), wheelY(wheel, wheelHand, 2.5), 0);
                    wheel.mouseMoved(farX, farY);
                    if (wheel.hoveredSlot() != wheelTongs || wheel.isClosing() || !ClientTongs.equipped(mc.player)) {
                        throw new IllegalStateException("Releasing in a different sector selected a tool");
                    }
                }
                if (ticks == 12) screenshot(mc, "tool-wheel-tap-outer-hover.png");
                if (ticks == 13) {
                    double x = wheelX(wheel, wheelTongs, 2.5);
                    double y = wheelY(wheel, wheelTongs, 2.5);
                    wheel.mouseClicked(x, y, 0);
                    wheel.mouseReleased(x, y, 0);
                    if (!wheel.isClosing()) throw new IllegalStateException("Outer-sector click did not select the tool");
                    advance();
                }
            }
            case 28 -> {
                if (ticks >= 10 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().is(net.minecraft.world.item.Items.IRON_AXE)) {
                        throw new IllegalStateException("Wheel did not equip inventory tool");
                    }
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    advance();
                }
            }
            case 29 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Wheel did not reopen");
                if (ticks >= 8) {
                    int slot = (ticks - 8) % ToolWheel.SLOTS;
                    wheel.mouseMoved(wheelX(wheel, slot, 0.6), wheelY(wheel, slot, 0.6));
                    if (wheel.hoveredSlot() >= 0) throw new IllegalStateException("A position inside the ring selected a tool");
                }
                if (ticks == 13) {
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    if (!wheel.isClosing()) throw new IllegalStateException("Releasing Tab in the center did not close the wheel");
                    stage = 46;
                    ticks = 0;
                }
            }
            case 46 -> {
                if (ticks >= 8 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().is(net.minecraft.world.item.Items.IRON_AXE)) {
                        throw new IllegalStateException("Releasing Tab inside the ring changed tools");
                    }
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    advance();
                }
            }
            case 47 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Wheel did not reopen");
                if (ticks == 8) {
                    wheel.mouseMoved(wheelX(wheel, wheelHand, 2.5), wheelY(wheel, wheelHand, 2.5));
                    if (wheel.hoveredSlot() != wheelHand) throw new IllegalStateException("Held Tab did not select the outer sector");
                }
                if (ticks == 13) {
                    screenshot(mc, "tool-wheel-outer-hover.png");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    stage = 30;
                    ticks = 0;
                }
            }
            case 30 -> {
                if (ticks >= 10 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().isEmpty()) throw new IllegalStateException("Empty hand selection failed");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    stage = 48;
                    ticks = 0;
                }
            }
            case 48 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel) || wheel.isClosing()) {
                    throw new IllegalStateException("Tab did not reopen the click wheel");
                }
                if (ticks == 10) {
                    wheelCursor(mc, wheel, wheelTongs);
                    if (wheel.hoveredSlot() != wheelTongs) throw new IllegalStateException("Click mode did not hover the tool");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    if (!wheel.isClosing()) throw new IllegalStateException("Second Tab press did not close the wheel");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    advance();
                }
            }
            case 49 -> {
                if (ticks >= 8 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().isEmpty()) throw new IllegalStateException("Cancel equipped the hovered tool");
                    ToolWheel.saveOrder(originalWheel);
                    LogUtils.getLogger().info("XBGD meal smoke passed: Tab tap and click, Tab cancel, hold and release, inner dead zone, outer hover and drag swap");
                    stage = -1;
                    if (Boolean.getBoolean("xbgd.wheelSmoke")) {
                        command(mc, "gamemode creative");
                        stage = 212;
                        ticks = 0;
                    }
                }
            }
            case 328 -> {
                if (ticks == 1) {
                    mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                    command(mc, "gamerule sendCommandFeedback false");
                    command(mc, "time set noon");
                    command(mc, "tp @s 0.5 180 0.5 0 36");
                }
                if (ticks == 32) {
                    command(mc, "fill -7 178 -7 7 179 9 minecraft:smooth_sandstone");
                    command(mc, "fill -6 179 1 6 179 8 minecraft:water");
                    command(mc, "tp @s 0.5 180 0.5 0 36");
                    command(mc, "kill @e[type=xbgd:fish_kong_que_ping,tag=xbgd_glow_probe]");
                    command(mc, "kill @e[type=xbgd:fish_xue_yu,tag=xbgd_glow_probe]");
                    command(mc, "summon xbgd:fish_kong_que_ping -0.4 179.53 2.9 {NoAI:1b,NoGravity:1b,Rotation:[90f,0f],Tags:[\"xbgd_glow_probe\"]}");
                    command(mc, "summon xbgd:fish_xue_yu 1.4 179.53 2.9 {NoAI:1b,NoGravity:1b,Rotation:[90f,0f],Tags:[\"xbgd_glow_probe\"]}");
                }
                if (ticks == 65) {
                    mc.gui.getChat().clearMessages(false);
                    var fish = mc.level.getEntitiesOfClass(SurfaceFish.class, mc.player.getBoundingBox().inflate(6));
                    if (fish.stream().noneMatch(f -> f.hasRareGlow() && AquaticSpawns.fixed(f.getType()) ==
                            AquaticCatalog.byId("fish_kong_que_ping")) ||
                            fish.stream().noneMatch(f -> !f.hasRareGlow() && AquaticSpawns.fixed(f.getType()) ==
                                    AquaticCatalog.byId("fish_xue_yu")))
                        throw new IllegalStateException("Rare and ordinary fish must have different visible rarity: "
                                + fish.stream().map(f -> f.getType() + "@" + f.position() + "=" + f.hasRareGlow()).toList());
                }
                if (ticks >= 68 && ticks <= 92 && ticks % 4 == 0)
                    screenshot(mc, "gold-fish-rim-" + ticks + ".png");
                if (ticks == 102) {
                    LogUtils.getLogger().info("XBGD gold fish visual smoke passed");
                    stage = -1;
                    mc.stop();
                }
            }
            case 313 -> {
                int schoolStart=120+FishingStruggle.BITE_TICK;
                int schoolCast=schoolStart+15;
                int afterSchool=schoolCast+FishSchoolTiming.BITE_TICK+140;
                if(ticks==15){
                    mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                    command(mc,"fill -4 179 -4 5 179 8 minecraft:stone");
                    command(mc,"fill -3 179 2 4 179 7 minecraft:water");
                    command(mc,"tp @s 0.5 180 0.5 0 25");
                    command(mc,"summon minecraft:cod 0.9 179 2.5 {NoAI:1b}");
                }
                if(ticks==20){
                    if(!(mc.screen instanceof FishingGuide))command(mc,"petitplanet_tutorial @s fishing");
                }
                if(ticks==30){
                    if(!(mc.screen instanceof FishingGuide guide))throw new IllegalStateException("Missing rod tutorial");
                    screenshot(mc,"fishing-guide.png");
                    guide.mouseClicked(guide.width/2.,guide.height-20,0);
                    guide.mouseReleased(guide.width/2.,guide.height-20,0);
                    if(!ToolWheel.equip(ToolWheel.Tool.FISHING))throw new IllegalStateException("Rod missing from wheel");
                }
                if(ticks==41){
                    if(!ClientShowcase.holdingRod(mc.player))throw new IllegalStateException("Rod not equipped");
                    command(mc,"petitplanet_strength setmax @s 2 true");
                    if (Boolean.getBoolean("xbgd.fishingDirectionSmoke")) {
                        stage=315;ticks=0;return;
                    }
                    command(mc,"summon minecraft:cod 0.5 179.5 3.5 {NoAI:1b}");
                    mc.options.keyAttack.setDown(true);
                    if (Boolean.getBoolean("xbgd.fishingVisualSmoke")) {
                        stage=319;ticks=0;return;
                    }
                }
                if(ticks==55){
                    if(ClientFishing.phase!=ClientFishing.Phase.AIM)throw new IllegalStateException("Rod did not start aiming");
                    screenshot(mc,"fishing-shoulder-aim.png");
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(new Fishing.Land(new Vec3(.5,179.888,3.5)));
                }
                if(ticks==63){
                    mc.options.keyAttack.setDown(false);
                    if(ClientFishing.phase!=ClientFishing.Phase.WAIT)throw new IllegalStateException("Cast rejected");
                    var surfaceTest=mc.level.getEntitiesOfClass(net.minecraft.world.entity.animal.AbstractFish.class,
                            mc.player.getBoundingBox().inflate(5)).stream()
                            .filter(f->Math.abs(f.getX()-.9)<.3&&Math.abs(f.getZ()-2.5)<.3).findFirst().orElseThrow();
                    if(surfaceTest.getY()<179.35)throw new IllegalStateException("Nearby fish did not rise toward the surface: y="+surfaceTest.getY()+", rod="+ClientShowcase.holdingRod(mc.player));
                    screenshot(mc,"fishing-shoulder-float.png");
                }
                if(ticks>=63 && ticks<54+FishingStruggle.BITE_TICK && ClientFishing.phase!=ClientFishing.Phase.WAIT)
                    throw new IllegalStateException("Bite before approach and three nudges finished");
                if(ticks==66) mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
                if(ticks==72) screenshot(mc,"fishing-crank-start.png");
                if(ticks==76) {
                    screenshot(mc,"fishing-crank-turn.png");
                    mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                }
                if(ticks>=78 && ticks<=94){
                    mc.player.setYRot(-105);
                    mc.player.setXRot(8);
                }
                if(ticks==83){
                    screenshot(mc,"fishing-grip-side.png");
                    var camera=mc.gameRenderer.getMainCamera();
                    castCameraFocus=mc.player.position().lerp(new Vec3(.5,179+8/9.,3.5),.5).add(0,2,0);
                    var look=new Vec3(camera.getLookVector());
                    var toFocus=castCameraFocus.subtract(camera.getPosition());
                    if(toFocus.normalize().dot(look)<.995 || toFocus.length()<3)
                        throw new IllegalStateException("Cast camera did not orbit the midpoint: "+toFocus+" vs "+look);
                    castCameraWall=net.minecraft.core.BlockPos.containing(castCameraFocus.subtract(look.scale(3.2)));
                    command(mc,"fill "+castCameraWall.offset(-1,0,0).toShortString().replace(",", "")
                            +" "+castCameraWall.offset(1,1,0).toShortString().replace(",", "")+" minecraft:stone");
                }
                if(ticks==94){
                    var camera=mc.gameRenderer.getMainCamera();
                    if(mc.level.getBlockState(castCameraWall).isAir() || camera.getPosition().distanceTo(castCameraFocus)>3.2 || mc.screen!=null)
                        throw new IllegalStateException("Cast camera failed to shorten at "+castCameraWall+" from "+castCameraFocus+" to "+camera.getPosition());
                    command(mc,"fill "+castCameraWall.offset(-1,0,0).toShortString().replace(",", "")
                            +" "+castCameraWall.offset(1,1,0).toShortString().replace(",", "")+" minecraft:air");
                }
                if(ticks==96){
                    mc.player.setYRot(0);
                    mc.player.setXRot(25);
                }
                if(ticks<schoolStart && ClientFishing.phase==ClientFishing.Phase.BITE && fishHookTick==0){
                    fishHookTick=ticks;
                    screenshot(mc,"fishing-shoulder-bite.png");
                }
                if(ticks==schoolStart){
                    if(ClientFishing.active())throw new IllegalStateException("Missed bite did not return");
                    fishHookTick=fishReturnTick=redLineTick=0;
                    command(mc,"tp @e[type=minecraft:cod,distance=..12] 20 180 20");
                    command(mc,"summon xbgd:small_fish_school 0.5 179.5 3.5 {NoAI:1b}");
                    mc.options.keyAttack.setDown(true);
                }
                if(ticks==schoolCast)net.neoforged.neoforge.network.PacketDistributor.sendToServer(new Fishing.Land(new Vec3(.5,179.888,3.5)));
                if(ticks==schoolCast+8)mc.options.keyAttack.setDown(false);
                if(ticks>schoolCast+15 && ticks<schoolCast+FishSchoolTiming.BITE_TICK+51){
                    mc.player.setYRot(-53);
                    mc.player.setXRot(38);
                }
                if(ticks==schoolCast+45){
                    var water=mc.level.getEntitiesOfClass(FishSchool.class,mc.player.getBoundingBox().inflate(10));
                    if(water.size()!=1 || water.getFirst().sample(0,0).opacity()!=1)
                        throw new IllegalStateException("Five visible silhouettes must share one entity");
                    screenshot(mc,"fishing-school.png");
                }
                if(ticks>schoolCast+8 && ClientFishing.phase==ClientFishing.Phase.BITE && fishHookTick==0){
                    if(ticks<schoolCast+FishSchoolTiming.BITE_TICK-3)throw new IllegalStateException("School bit too early");
                    fishHookTick=ticks;
                    screenshot(mc,"fishing-school-bite.png");
                }
                if(ticks==schoolCast+FishSchoolTiming.BITE_TICK-2 && ClientFishing.phase==ClientFishing.Phase.WAIT)
                    screenshot(mc,"fishing-school-final-approach.png");
                if(ticks>schoolCast+8 && fishHookTick>0 && ticks==fishHookTick+8){
                    var school=mc.level.getEntitiesOfClass(FishSchool.class,mc.player.getBoundingBox().inflate(10)).getFirst();
                    var center=new Vec3(.5,0,3.5);
                    for(int member=0;member<FishSchool.COUNT;member++){
                        var motion=school.sample(member,1);
                        if(motion.opacity()!=1)
                            throw new IllegalStateException("School faded before the one-second pause elapsed");
                        var position=school.getPosition(1).add(motion.offset().yRot(
                                (float)Math.toRadians(-school.getViewYRot(1))));
                        double distance=position.subtract(center).horizontalDistance();
                        if(member==FishSchool.SURVIVOR ? distance>.18 : distance<.46)
                            throw new IllegalStateException("Only one fish should hold at the float: member "
                                    +member+" was "+distance+" blocks away");
                    }
                    screenshot(mc,"fishing-school-bite-hold.png");
                }
                if(ticks>schoolCast+8 && fishHookTick>0 && ticks==fishHookTick+12)mc.options.keyAttack.setDown(true);
                if(ticks>schoolCast+8 && fishHookTick>0 && ticks==fishHookTick+13)mc.options.keyAttack.setDown(false);
                if(ticks>schoolCast+8 && fishHookTick>0 && ticks==fishHookTick+36){
                    var school=mc.level.getEntitiesOfClass(FishSchool.class,mc.player.getBoundingBox().inflate(10)).getFirst();
                    for(int member=0;member<FishSchool.COUNT;member++){
                        float opacity=school.sample(member,0).opacity();
                        if(member==FishSchool.SURVIVOR ? opacity!=0 : opacity<=0 || opacity>=1)
                            throw new IllegalStateException("An early catch should still let the four remaining fish swim away");
                    }
                    screenshot(mc,"fishing-school-dispersal.png");
                }
                if(ticks>schoolCast+8 && ClientFishing.phase==ClientFishing.Phase.REEL)
                    throw new IllegalStateException("A school catch must skip the tension gauge");
                if(ticks>schoolCast+8 && ClientFishing.phase==ClientFishing.Phase.RETURN
                        && ClientFishing.outcome==ClientFishing.Return.CAUGHT && fishReturnTick==0)fishReturnTick=ticks;
                if(fishReturnTick!=0 && ticks==fishReturnTick+8)screenshot(mc,"fishing-catch-airborne.png");
                if(fishReturnTick!=0 && ticks==fishReturnTick+15)
                    MealNetwork.send(MealNetwork.Action.ROD_PRESS,0);
                if(fishReturnTick!=0 && ticks==fishReturnTick+28) {
                    long count = 0;
                    for (var entry : MealNetwork.clientBackpack.entries())
                        if (AquaticCatalog.of(entry.stack()) != null) count += entry.count();
                    if (count != 1) throw new IllegalStateException("One cast awarded " + count + " aquatic specimens");
                }
                if(fishReturnTick > 0 && redLineTick == 0 && ClientFishing.catchDialog() != null) redLineTick = ticks;
                if(redLineTick > 0 && ticks==redLineTick+1){
                    var dialogue = ClientFishing.catchDialog();
                    if(dialogue==null || dialogue.page()!=0)
                        throw new IllegalStateException("First catch dialogue did not appear: "+ClientFishing.phase);
                    screenshot(mc,"fishing-first-inspection.png");
                    mc.options.keyAttack.setDown(true);
                }
                if(redLineTick > 0 && ticks==redLineTick+2)mc.options.keyAttack.setDown(false);
                if(redLineTick > 0 && ticks==redLineTick+4){
                    var dialogue=ClientFishing.catchDialog();
                    if(dialogue==null || dialogue.page()!=0 || !dialogue.ready(net.minecraft.Util.getMillis()))
                        throw new IllegalStateException("Left click did not complete the first page");
                    screenshot(mc,"fishing-dialogue-page-one.png");
                    mc.options.keyAttack.setDown(true);
                }
                if(redLineTick > 0 && ticks==redLineTick+5)mc.options.keyAttack.setDown(false);
                if(redLineTick > 0 && ticks==redLineTick+7){
                    var dialogue=ClientFishing.catchDialog();
                    if(dialogue==null || dialogue.page()!=1)
                        throw new IllegalStateException("Second page or catch pose was lost");
                    mc.options.keyAttack.setDown(true);
                }
                if(redLineTick > 0 && ticks==redLineTick+8)mc.options.keyAttack.setDown(false);
                if(redLineTick > 0 && ticks==redLineTick+10){
                    screenshot(mc,"fishing-dialogue-page-two.png");
                    mc.options.keyAttack.setDown(true);
                }
                if(redLineTick > 0 && ticks==redLineTick+11)mc.options.keyAttack.setDown(false);
                if(ticks==afterSchool){
                    if(redLineTick==0 || ClientFishing.active())throw new IllegalStateException("Completing dialogue did not restore controls");
                    mc.options.keyAttack.setDown(true);
                }
                if(ticks==afterSchool+13)net.neoforged.neoforge.network.PacketDistributor.sendToServer(new Fishing.Land(new Vec3(.5,179.888,3.5)));
                if(ticks==afterSchool+17)mc.options.keyAttack.setDown(false);
                if(ticks==afterSchool+23){
                    if(ClientFishing.phase!=ClientFishing.Phase.WAIT)throw new IllegalStateException("Missing manual retract setup");
                    keyboard(mc,org.lwjgl.glfw.GLFW.GLFW_KEY_E);
                    mc.options.keyAttack.setDown(true);
                }
                if(ticks==afterSchool+26){
                    if(ClientFishing.phase!=ClientFishing.Phase.RETURN || mc.screen!=null)
                        throw new IllegalStateException("Manual retract or inventory lock failed");
                    mc.options.keyAttack.setDown(false);
                }
                if(ticks==afterSchool+51){
                    if(ClientFishing.active())throw new IllegalStateException("Manual retract did not finish");
                    mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                    mc.player.setYRot(0);
                    mc.player.setXRot(18);
                    mc.gui.getChat().clearMessages(false);
                    command(mc,"gamerule doDaylightCycle false");
                    command(mc,"time set noon");
                }
                if(ticks==afterSchool+69){
                    mc.gui.getChat().clearMessages(false);
                    screenshot(mc,"fishing-rod-day.png");
                    command(mc,"time set midnight");
                }
                if(ticks==afterSchool+93){
                    mc.gui.getChat().clearMessages(false);
                    screenshot(mc,"fishing-rod-night.png");
                    command(mc,"time set noon");
                    command(mc,"execute if entity @e[type=minecraft:cod,distance=..12] run kill @e[type=minecraft:cod,distance=..12]");
                    stage=318;ticks=0;return;
                }
            }
            case 318 -> {
                if(ticks==1){
                    mc.player.setXRot(8);
                    command(mc,"summon minecraft:cod 1.5 179.5 14.5 {NoAI:1b,NoGravity:1b,Tags:[\"xbgd_render_probe\"]}");
                }
                if(ticks==4)MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
                if(ticks==7)screenshot(mc,"fishing-rod-stow.png");
                if(ticks==21)screenshot(mc,"fishing-distant-vanilla.png");
                if(ticks==24 && !ToolWheel.equip(ToolWheel.Tool.FISHING))
                    throw new IllegalStateException("Could not re-equip the rod");
                if(ticks==27)screenshot(mc,"fishing-rod-draw.png");
                if(ticks==47){
                    screenshot(mc,"fishing-distant-shadow.png");
                    if(!sawDistantVanillaFish || !sawDistantFishHidden || sawDistantFishFallback)
                        throw new IllegalStateException("Dry distant fish leaked into the shadow renderer: unarmed="
                                +sawDistantVanillaFish+", hidden="+sawDistantFishHidden+", fallback="+sawDistantFishFallback);
                    command(mc,"kill @e[tag=xbgd_render_probe]");
                    mc.player.setXRot(18);
                }
                if(ticks==50)mc.options.keyAttack.setDown(true);
                if(ticks==63)net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        new Fishing.Land(new Vec3(.5,179.888,3.5)));
                if(ticks==66)mc.options.keyAttack.setDown(false);
                if(ticks==72) {
                    if(ClientFishing.phase!=ClientFishing.Phase.WAIT)
                        throw new IllegalStateException("Could not start the large-fish presentation probe");
                    var giant = AquaticCatalog.byId("fish_ju_gu_she_yu").stack();
                    // Replay a repeat-gold result to make the large-fish visual probe deterministic.
                    ClientFishing.caught(new Fishing.Catch(-2, false, giant,
                            FishingCatch.display(false, false, CatchQuality.RADIANT, FishingCatch.LARGE_LENGTH)));
                    MealNetwork.send(MealNetwork.Action.ROD_CANCEL, 0);
                }
                if(ticks==85)screenshot(mc,"fishing-giant-surface.png");
                if(ticks==121)screenshot(mc,"fishing-giant-lift.png");
                if(ticks==148) {
                    if(ClientFishing.phase!=ClientFishing.Phase.INSPECT)
                        throw new IllegalStateException("Repeat large catch must embrace");
                    screenshot(mc,"fishing-giant-embrace.png");
                    checkCatchSky(mc);
                }
                if(ticks==179) {
                    var dialogue=ClientFishing.catchDialog();
                    if(ClientFishing.phase!=ClientFishing.Phase.INSPECT || dialogue==null || dialogue.page()!=0)
                        throw new IllegalStateException("Repeat large catch must hold the pose with dialogue");
                    screenshot(mc,"fishing-giant-dialogue.png");
                    clickFishing();
                }
                if(ticks==182){
                    var dialogue=ClientFishing.catchDialog();
                    if(dialogue==null || dialogue.page()!=1)
                        throw new IllegalStateException("Repeat large catch did not open the second page");
                    clickFishing();
                }
                if(ticks==185)clickFishing();
                if(ticks==200) {
                    if(ClientFishing.active() || mc.options.getCameraType()!=net.minecraft.client.CameraType.FIRST_PERSON)
                        throw new IllegalStateException("Large catch did not restore the camera");
                    command(mc,"petitplanet_strength setmax @s 1 true");
                    stage=314;ticks=0;
                }
            }
            case 317 -> checkAquatic(mc);
            case 319 -> {
                if(ticks==1){
                    command(mc,"gamerule doDaylightCycle false");
                    command(mc,"time set noon");
                    putTestSoup(mc,-1.2);
                    mc.options.hideGui=false;
                    mc.player.setYRot(0);
                    mc.player.setXRot(30);
                }
                if(ticks==10){
                    var hit=ClientFishing.aim();
                    Vec3 center=hit.getLocation();
                    command(mc,"summon minecraft:cod "+center.x+" "+(center.y-.37)+" "+center.z+" {NoAI:1b}");
                }
                if(ticks==15){
                    if (ClientFishing.phase!=ClientFishing.Phase.AIM) throw new IllegalStateException("Missing aim mode");
                    if (!GroundParcel.canBatchPickUp(mc.player) || !sawFishingPickupLayer)
                        throw new IllegalStateException("Fishing HUD probe must suppress an available nearby pickup");
                    checkAim(mc, FishingAimRender.Target.FISH, "fishing-aim-fish.png");
                }
                if(ticks==18){
                    mc.player.setYRot(-42);
                    mc.player.setXRot(31);
                }
                if(ticks==32){
                    if(Math.abs(mc.player.yBodyRot - mc.player.getYRot())>.1f
                            || Math.abs(mc.player.yHeadRot - mc.player.getYRot())>.1f)
                        throw new IllegalStateException("Aiming must turn the player and held rod with the camera");
                    checkAim(mc, FishingAimRender.Target.WATER, "fishing-aim-empty.png");
                }
                if(ticks==35){
                    mc.player.setYRot(0);
                    mc.player.setXRot(65);
                }
                if(ticks==48)checkAim(mc, FishingAimRender.Target.BLOCK, "fishing-aim-blocked.png");
                if(ticks==50)mc.options.keyAttack.setDown(false);
                if(ticks==52 && ClientFishing.phase==ClientFishing.Phase.RETURN)
                    screenshot(mc,"fishing-return-hud.png");
                if(ticks==80){
                    if(ClientFishing.active())throw new IllegalStateException("Blocked cast did not cancel");
                    if(!sawRestoredPickupLayer || !GroundParcel.canBatchPickUp(mc.player))
                        throw new IllegalStateException("Pickup did not return after fishing");
                    screenshot(mc,"fishing-hud-restored.png");
                    command(mc,"time set midnight");
                    mc.player.setXRot(16);
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    var model = mc.getModelManager().getModel(net.minecraft.client.resources.model.ModelResourceLocation
                            .standalone(Xbgd.id("item/fishing_rod_held")));
                    if (!model.getRenderTypes(new ItemStack(Xbgd.ROD.get()), true)
                            .equals(List.of(net.neoforged.neoforge.client.NeoForgeRenderTypes.ITEM_LAYERED_SOLID.get())))
                        throw new IllegalStateException("Held rod did not bake into the solid render layer");
                }
                if(ticks==109)screenshot(mc,"fishing-rod-front-night.png");
                if(ticks==112){
                    mc.player.setYRot(-45);
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                }
                if(ticks==119)screenshot(mc,"fishing-rod-oblique-night.png");
                if(ticks==123){
                    mc.options.hideGui=false;
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                }
                if(ticks==129)screenshot(mc,"fishing-rod-first-person-night.png");
                if(ticks==133){
                    command(mc,"time set noon");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    mc.player.setYRot(0);
                    mc.player.setXRot(65);
                }
                if(ticks==139){
                    if(ClientFishing.aimTarget(ClientFishing.aim())!=FishingAimRender.Target.BLOCK)
                        throw new IllegalStateException("Quick cast fixture must aim at land");
                    clickFishing();
                }
                if(ticks==142){
                    if(ClientFishing.active() || Math.abs(ClientFishing.headShake(net.minecraft.Util.getMillis()))<.001)
                        throw new IllegalStateException("A quick click on land must shake the player's head without casting");
                    screenshot(mc,"fishing-tap-land.png");
                }
                if(ticks==155){
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    mc.player.setXRot(30);
                }
                if(ticks==160){
                    if(ClientFishing.aimTarget(ClientFishing.aim())==FishingAimRender.Target.BLOCK)
                        throw new IllegalStateException("Quick cast fixture must aim at water");
                    clickFishing();
                }
                if(ticks==170){
                    if(ClientFishing.phase!=ClientFishing.Phase.WAIT || mc.options.getCameraType()!=CameraType.THIRD_PERSON_BACK)
                        throw new IllegalStateException("A quick click on water must cast and switch camera");
                    screenshot(mc,"fishing-tap-water.png");
                    clickFishing();
                }
                if(ticks==206) {
                    if(ClientFishing.active() || mc.options.getCameraType()!=CameraType.FIRST_PERSON)
                        throw new IllegalStateException("Retracting a quick cast must restore the original camera");
                    LogUtils.getLogger().info("XBGD fishing aim and rod smoke passed");
                    stage=-1;mc.stop();
                }
            }
            case 314 -> {
                if(ticks==8 || ticks==63)mc.options.keyAttack.setDown(true);
                if(ticks==24 || ticks==79){
                    if(ClientFishing.active() || !ClientExhaustion.movementLocked(mc.player))
                        throw new IllegalStateException("Strength gate failed at "+state.strength());
                    if(ticks==24)screenshot(mc,"fishing-strength-denied.png");
                    mc.options.keyAttack.setDown(false);
                }
                if(ticks==32)command(mc,"petitplanet_strength remove @s 1");
                if(ticks==93){
                    command(mc,"petitplanet_strength setmax @s 2 true");
                    var settings=new PlanetSettings(null);
                    mc.setScreen(settings);
                    if(PlanetSettings.detailedFishingRod() || PlanetSettings.detailedFishShadows())
                        throw new IllegalStateException("Fishing artwork must default to MC style");
                    for (String label : List.of("settings.xbgd.rod_model_style","settings.xbgd.fish_shadow_style")) {
                        settings.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b
                                && b.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                                && t.getKey().equals(label)).findFirst().map(c->(net.minecraft.client.gui.components.Button)c)
                                .orElseThrow().onPress();
                    }
                    if(!PlanetSettings.detailedFishingRod() || !PlanetSettings.detailedFishShadows())
                        throw new IllegalStateException("Detailed style controls did not apply");
                    screenshot(mc,"fishing-model-settings.png");
                    mc.setScreen(null);
                    stage=315;ticks=0;return;
                }
            }
            case 315, 316 -> {
                boolean overload=stage==315;
                if(ticks==1){
                    fishHookTick=fishReturnTick=redLineTick=0;
                    sawYellowLine=sawRedLine=sawEscapeWarning=false;
                    farthestFish=0;
                    runLaneX=previousRunZ=Double.NaN;
                    sawCounterPull=false;
                    command(mc,"fillbiome 0 179 3 0 179 3 minecraft:ocean");
                    command(mc,"kill @e[type=xbgd:large_fish,tag=xbgd_struggle_probe]");
                    command(mc,"summon xbgd:large_fish 0.5 179.5 3.88 {NoAI:1b,Tags:[\"xbgd_struggle_probe\"]}");
                    if(!overload){
                        command(mc,"fill -3 179 6 4 179 6 minecraft:stone");
                        command(mc,"petitplanet_fishing debug @s false");
                    }
                    if (!overload && !Boolean.getBoolean("xbgd.fishingDirectionSmoke")) {
                        var settings=new PlanetSettings(null);
                        mc.setScreen(settings);
                        for(String label:List.of("settings.xbgd.rod_model_style","settings.xbgd.fish_shadow_style")){
                            settings.children().stream().filter(c->c instanceof Button b
                                    && b.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                                    && t.getKey().equals(label)).findFirst().map(c->(Button)c).orElseThrow().onPress();
                        }
                        mc.setScreen(null);
                    }
                }
                if(ticks==8){
                    mc.gui.getChat().clearMessages(false);
                    mc.options.keyAttack.setDown(true);
                }
                if(ticks==19){
                    if(ClientFishing.phase!=ClientFishing.Phase.AIM)throw new IllegalStateException("Strength 2 must allow fishing");
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(new Fishing.Land(new Vec3(.5,179.888,3.5)));
                }
                if(ticks==25){
                    mc.options.keyAttack.setDown(false);
                    pinSeaCatch(mc);
                }
                if(ticks>=25 && ClientFishing.active()){
                    mc.player.setYRot(-59);
                    mc.player.setXRot(43);
                }
                if(ticks==63 && overload)screenshot(mc,"fishing-high-detail-models.png");
                if(ClientFishing.phase==ClientFishing.Phase.BITE && fishHookTick==0){
                    if(ticks<19+140-3)throw new IllegalStateException("Single fish bit too early: "+(ticks-19));
                    fishHookTick=ticks;
                    LogUtils.getLogger().info("XBGD single fish bite after {} ticks",ticks-19);
                }
                // The bite packet can arrive before the client fish finishes interpolating to the float.
                if(fishHookTick>0 && ticks==fishHookTick+6){
                    if(ClientFishing.phase!=ClientFishing.Phase.BITE)
                        throw new IllegalStateException("Bite ended before the hook input");
                    var fish=mc.level.getEntitiesOfClass(SurfaceFish.class,
                            mc.player.getBoundingBox().inflate(10)).stream().findFirst().orElseThrow();
                    Vec3 anchor=new Vec3(.5,179.55,3.5);
                    Vec3 mouth=fish.position().add(Vec3.directionFromRotation(0,fish.getYRot()).scale(Fishing.mouthReach(fish)));
                    if(fish.position().subtract(anchor).horizontalDistance()<.28 || mouth.subtract(anchor).horizontalDistance()>.24)
                        throw new IllegalStateException("Fish did not touch float with its mouth: "+fish.position()+" -> "+mouth);
                    runLaneX=fish.getX();
                    if(overload)screenshot(mc,"fishing-mouth-at-float.png");
                    mc.options.keyAttack.setDown(true);
                }
                if(!overload && fishHookTick>0 && ticks==fishHookTick+8)mc.options.keyAttack.setDown(false);
                if(ClientFishing.phase==ClientFishing.Phase.REEL){
                    if(fishHookTick>0 && ticks==fishHookTick+14)
                        screenshot(mc,overload?"fishing-reel-hud-pressed.png":"fishing-reel-hud-released.png");
                    if(!overload && fishHookTick>0 && ticks==fishHookTick+22)
                        screenshot(mc,"fishing-reel-hud-rotated.png");
                    var hookFish=mc.level.getEntitiesOfClass(SurfaceFish.class,
                            mc.player.getBoundingBox().inflate(10)).stream().findFirst().orElseThrow();
                    double distance=hookFish.getZ()-3.5;
                    if(Math.abs(hookFish.getX()-runLaneX)>.025)
                        throw new IllegalStateException("Hooked fish left the cast lane: "+hookFish.position());
                    float viewYaw=net.minecraft.util.Mth.wrapDegrees(hookFish.getViewYRot(1));
                    if(ticks>fishHookTick+18 && Math.abs(viewYaw)>5)
                        throw new IllegalStateException("Struggling fish turned back toward the player: "+viewYaw);
                    if(!overload && ticks>fishHookTick+18 && hookFish.getZ()<previousRunZ-.025)
                        throw new IllegalStateException("Released fish swam back toward the player");
                    previousRunZ=hookFish.getZ();
                    if(!overload && hookFish.getZ()>=6)
                        throw new IllegalStateException("Escaping fish crossed the stone bank");
                    if(distance>.8 && farthestFish<=.8 && overload){
                        if(ClientFishing.debugMeter())throw new IllegalStateException("Fishing meter visible by default");
                        screenshot(mc,"fishing-struggle-run.png");
                        command(mc,"petitplanet_fishing debug @s true");
                    }
                    farthestFish=Math.max(distance,farthestFish);
                    if(overload && farthestFish>.8 && farthestFish-distance>.55 && !sawCounterPull){
                        sawCounterPull=true;
                        screenshot(mc,"fishing-struggle-counterpull.png");
                    }
                    if(overload && ClientFishing.lineColor()==FishingReel.YELLOW_COLOR && !sawYellowLine){
                        sawYellowLine=true;
                        screenshot(mc,"fishing-line-yellow.png");
                    }
                    if(overload && ClientFishing.lineColor()==FishingReel.RED_COLOR && !sawRedLine && farthestFish>.8){
                        sawRedLine=true;
                        redLineTick=ticks;
                        if(!ClientFishing.debugMeter())throw new IllegalStateException("Fishing debug command did not enable meter");
                        mc.gui.getChat().clearMessages(false);
                    }
                    if(redLineTick!=0 && ticks==redLineTick+2 && ClientFishing.lineColor()==FishingReel.RED_COLOR){
                        screenshot(mc,"fishing-line-red.png");
                    }
                    if(!overload && ClientFishing.escapeWarning() && !sawEscapeWarning){
                        sawEscapeWarning=true;
                        if(ClientFishing.debugMeter() || (!Boolean.getBoolean("xbgd.fishingDirectionSmoke") && PlanetSettings.detailedFishingRod()))
                            throw new IllegalStateException("Debug meter or MC rod style did not switch");
                        screenshot(mc,"fishing-escape-warning.png");
                    }
                }
                if(fishHookTick>0 && ClientFishing.phase==ClientFishing.Phase.RETURN && fishReturnTick==0){
                    var expected=overload?ClientFishing.Return.OVERLOAD:ClientFishing.Return.SLACK;
                    if(ClientFishing.outcome!=expected || (overload?!(sawYellowLine&&sawRedLine):!sawEscapeWarning))
                        throw new IllegalStateException("Wrong loss sequence: "+ClientFishing.outcome+" expected "+expected);
                    if(overload ? !sawCounterPull : farthestFish<1.85)
                        throw new IllegalStateException("Unexpected fish movement: "+farthestFish+", counterpull="+sawCounterPull);
                    LogUtils.getLogger().info("XBGD fish movement: overload={}, run={} blocks, counterpull={}",
                            overload,farthestFish,sawCounterPull);
                    fishReturnTick=ticks;
                    mc.options.keyAttack.setDown(false);
                }
                if(fishReturnTick>0 && ticks==fishReturnTick+7)
                    screenshot(mc,overload?"fishing-line-snap.png":"fishing-escape-snap.png");
                if(fishReturnTick>0 && ticks>=fishReturnTick+29){
                    if(ClientFishing.active() || mc.level.getEntitiesOfClass(SurfaceFish.class,
                            mc.player.getBoundingBox().inflate(10)).size()!=1)
                        throw new IllegalStateException("Fish did not survive a lost hook");
                    if(overload){stage=316;ticks=0;return;}
                    if(Boolean.getBoolean("xbgd.fishingDirectionSmoke")){stage=320;ticks=0;return;}
                    LogUtils.getLogger().info("XBGD fishing smoke passed");stage=-1;mc.stop();
                }
                if(ticks>245+FishingStruggle.BITE_TICK-70)
                    throw new IllegalStateException("Fishing loss scenario timed out: "+ClientFishing.phase);
            }
            case 322 -> {
                AquaticFieldSmoke.tick(mc);
                ticks = 0;
            }
            case 320, 321 -> {
                boolean capture=stage==321;
                if(ticks==1){
                    fishHookTick=fishReturnTick=0;
                    command(mc,"kill @e[type=xbgd:large_fish,tag=xbgd_struggle_probe]");
                    command(mc,"kill @e[type=xbgd:small_fish_school,tag=xbgd_timing_probe]");
                    command(mc,"fillbiome 0 179 3 0 179 3 minecraft:river");
                    command(mc,"summon xbgd:small_fish_school 0.5 179.5 3.5 {NoAI:1b,Tags:[\"xbgd_timing_probe\"]}");
                    command(mc,"petitplanet_strength setmax @s 2 true");
                }
                if(ticks==10)net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        new Fishing.Land(new Vec3(.5,179.888,3.5),true));
                if(ticks>10 && ClientFishing.phase==ClientFishing.Phase.BITE && fishHookTick==0){
                    int wait=ticks-10;
                    if(Math.abs(wait-190)>4)throw new IllegalStateException("Wrong school bite timing: "+wait);
                    fishHookTick=ticks;
                    LogUtils.getLogger().info("XBGD school bite after {} ticks",wait);
                }
                if(fishHookTick>0 && ticks==fishHookTick+6){
                    var school=mc.level.getEntitiesOfClass(FishSchool.class,mc.player.getBoundingBox().inflate(10)).getFirst();
                    for(int member=0;member<FishSchool.COUNT;member++){
                        var motion=school.sample(member,1);
                        if(motion.opacity()!=1 || motion.tap()!=(member==FishSchool.SURVIVOR?1:0))
                            throw new IllegalStateException("Only one fish should stay on the hook at the bite");
                    }
                }
                if(capture && fishHookTick>0 && ticks==fishHookTick+8)mc.options.keyAttack.setDown(true);
                if(capture && fishHookTick>0 && ticks==fishHookTick+10)mc.options.keyAttack.setDown(false);
                if(fishHookTick>0 && fishReturnTick==0 && ClientFishing.phase==ClientFishing.Phase.RETURN){
                    var expected=capture?ClientFishing.Return.CAUGHT:ClientFishing.Return.MISSED;
                    int expectedTicks=capture?8:20;
                    if(ClientFishing.outcome!=expected || Math.abs(ticks-fishHookTick-expectedTicks)>4)
                        throw new IllegalStateException("Wrong school catch outcome: "+ClientFishing.outcome);
                    fishReturnTick=ticks;
                }
                if(!capture && fishReturnTick>0 && !ClientFishing.active()){
                    stage=321;ticks=0;return;
                }
                if(capture && fishReturnTick>0 && ticks==fishReturnTick+20){
                    long count=0;
                    for(var entry:MealNetwork.clientBackpack.entries())
                        if(AquaticCatalog.of(entry.stack())!=null)count+=entry.count();
                    if(count!=1)throw new IllegalStateException("The school cast should award exactly one fish, got "+count);
                    LogUtils.getLogger().info("XBGD fishing smoke passed");stage=-1;mc.stop();
                }
                if(ticks>275)throw new IllegalStateException("School bite scenario timed out: "+ClientFishing.phase);
            }
            case 212 -> {
                if (ticks == 8) ClientBackpack.switchTo(false);
                if (ticks == 14) openCreativeTab((CreativeModeInventoryScreen) mc.screen);
                if (ticks == 18 || ticks == 26 || ticks == 34) {
                    var screen = (CreativeModeInventoryScreen) mc.screen;
                    int group = (ticks - 18) / 8;
                    if (group > 0) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                            new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(screen,
                                    screen.getGuiLeft()-11, screen.getGuiTop()+10+group*18, 0));
                    var items = screen.getMenu().items;
                    var ids = items.stream().map(stack -> net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(stack.getItem()).getPath()).toList();
                    int first = java.util.Collections.indexOfSubList(ids,
                            List.of("apple","plum","mango","avocado","cactus_fruit"));
                    if (first < 0) throw new IllegalStateException("Missing ordered fruits in creative category " + group);
                    int rows = (items.size()+8)/9 - 5;
                    float scroll = rows <= 0 ? 0 : Math.clamp((first/9-1)/(float)rows,0,1);
                    ((xbgd.mixin.CreativeTabAccess)screen).xbgd$setScroll(scroll);
                    screen.getMenu().scrollTo(scroll);
                }
                if (ticks == 23 || ticks == 31 || ticks == 39) screenshot(mc, "creative-fruits-"+((ticks-23)/8)+".png");
                if (ticks == 41) {
                    LogUtils.getLogger().info("XBGD creative fruit order passed");
                    stage = -1;
                    mc.stop();
                }
            }
            case 31 -> {
                if (ticks == 10) {
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_E);
                    advance();
                }
            }
            case 32 -> {
                if (ticks == 10) {
                    if (!(mc.screen instanceof BackpackScreen bag)) throw new IllegalStateException("E failed to open backpack");
                    screenshot(mc, "backpack-main.png");
                    bag.mouseClicked(15, 15, 0);
                    if (!(mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)) {
                        throw new IllegalStateException("Switch to vanilla inventory failed");
                    }
                    advance();
                }
            }
            case 33 -> {
                if (ticks == 10) {
                    var screen = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.screen;
                    screenshot(mc, "backpack-inventory-switch.png");
                    openCreativeTab((CreativeModeInventoryScreen) screen);
                }
                if (ticks == 15) {
                    var screen = (CreativeModeInventoryScreen) mc.screen;
                    screenshot(mc, "creative-tab.png");
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                            new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(
                                    screen, ClientBackpack.x(screen) + 7, ClientBackpack.y(screen) + 8, 0));
                    if (!(mc.screen instanceof BackpackScreen)) throw new IllegalStateException("Switch to backpack failed");
                    stage = 50;
                    ticks = 0;
                }
            }
            case 50 -> {
                if (ticks == 10 && mc.screen instanceof BackpackScreen bag) {
                    int filterX = bag.width - bag.panelWidth() + 16;
                    bag.mouseClicked(filterX, bag.height - 14, 0);
                }
                if (ticks == 18 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-filter.png");
                    int x = Math.max(8, bag.width - bag.panelWidth() + 16);
                    int y = bag.height - 50;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseDragged(x, y - 95, 0, 0, -95);
                    bag.mouseReleased(x, y - 95, 0);
                }
                if (ticks == 36 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-filter-bottom.png");
                    int x = bag.width - bag.panelWidth() + 16;
                    int y = bag.height - 39;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 39 && mc.screen instanceof BackpackScreen bag) {
                    bag.mouseClicked(bag.width - bag.panelWidth() + 16, bag.height - 14, 0);
                }
                if (ticks == 46 && mc.screen instanceof BackpackScreen bag) {
                    int x = bag.width - bag.panelWidth() + 16;
                    int viewport = Math.min(105, Math.max(1, bag.height - 40));
                    int y = bag.height - 19 - viewport;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 49 && mc.screen instanceof BackpackScreen bag) {
                    bag.mouseClicked(20, bag.height - 19, 0);
                    if (mc.screen != bag) throw new IllegalStateException("Meal shortcut replaced the backpack");
                }
                if (ticks == 57 && mc.screen instanceof BackpackScreen bag) {
                    int x = bag.width - bag.panelWidth() + 6 + bag.stride() / 2;
                    int y = 28 + bag.stride() / 2;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 65 && mc.screen instanceof BackpackScreen bag) {
                    if (!state.carries(soup)) throw new IllegalStateException("Backpack consumable did not enter the meal bag");
                    screenshot(mc, "backpack-meal-expanded.png");
                    int panelWidth = Math.min(128, Math.max(70, bag.width - bag.panelWidth() - 20));
                    bag.mouseClicked(15 + panelWidth / 6, bag.height - 64, 0);
                }
                if (ticks == 72 && mc.screen instanceof BackpackScreen bag) {
                    if (state.carries(soup)) throw new IllegalStateException("Backpack meal minus button did not remove carried meal");
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 3, 0);
                }
                if (ticks == 75 && mc.screen instanceof BackpackScreen bag) {
                    bag.mouseClicked(20, bag.height - 19, 0);
                }
                if (ticks == 78 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-quick-outfit.png");
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2, 0);
                    int sortX = bag.width - bag.panelWidth() + 29 + (bag.panelWidth() - 60) / 2;
                    bag.mouseClicked(sortX, bag.height - 14, 0);
                }
                if (ticks == 88 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-sort.png");
                    int x = bag.width - bag.panelWidth() + 29 + (bag.panelWidth() - 60) / 2;
                    int viewport = Math.min(105, Math.max(1, bag.height - 40));
                    int top = bag.height - 29 - viewport;
                    int row = Math.min(21, viewport / 5);
                    bag.mouseClicked(x, top + 2 * row + 7, 0);
                    bag.mouseClicked(x, top + 4 * row + 7, 0);
                }
                if (ticks == 92 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-sort-price-reverse.png");
                    int x = bag.width - bag.panelWidth() + 29 + (bag.panelWidth() - 60) / 2;
                    bag.mouseClicked(x, bag.height - 14, 0);
                    stage = 34;
                    ticks = 0;
                }
            }
            case 34 -> {
                if (ticks == 12 && mc.screen instanceof BackpackScreen bag) {
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2, 0);
                }
                if (ticks == 17 && mc.screen instanceof BackpackScreen bag) {
                    int x = bag.width - bag.panelWidth() + 6 + bag.stride() / 2;
                    int y = 28 + bag.stride() / 2;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 27 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-crab-details.png");
                    int detail = Math.min(138, Math.max(70, bag.width - bag.panelWidth() - 12));
                    bag.mouseClicked(bag.width - bag.panelWidth() + 3 - detail / 2, Math.max(28, (bag.height - 145) / 2) + 107, 0);
                }
                if (ticks >= 32 && mc.screen == null) {
                    advance();
                }
            }
            case 35 -> {
                if (ticks == 6) {
                    if (!ClientParcels.active(mc.player)) throw new IllegalStateException("Missing drop movement lock");
                    screenshot(mc, "backpack-drop.png");
                }
                if (ticks == 28) {
                    if (!storedSizes().equals(List.of(1425))) {
                        throw new IllegalStateException("Price descending did not place the higher-priced crab first");
                    }
                    MealNetwork.drop(specimenSlot(), 0, 1);
                    advance();
                }
            }
            case 36 -> {
                if (ticks == 40) {
                    GroundParcel box = GroundParcel.nearest(mc.player);
                    if (box == null || box.count() != 2 || box.sizeScale() < 1.2f
                            || !storedSizes().isEmpty()) {
                        throw new IllegalStateException("Crab parcels did not merge without auto-pickup");
                    }
                    screenshot(mc, "backpack-ground-crab.png");
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_F);
                    advance();
                }
            }
            case 37 -> {
                if (ticks == 9) {
                    if (!ClientParcels.active(mc.player)) throw new IllegalStateException("Missing pickup movement lock");
                    screenshot(mc, "backpack-pickup.png");
                }
                if (ticks == 35) {
                    var sizes = storedSizes();
                    if (!sizes.equals(List.of(1425, 1750)) || GroundParcel.nearest(mc.player) != null) {
                        throw new IllegalStateException("Pickup did not preserve each specimen size: " + sizes);
                    }
                    MealNetwork.drop(-1, 0, 80);
                    advance();
                }
            }
            case 38 -> {
                if (ticks == 30) {
                    GroundParcel parcel = GroundParcel.nearest(mc.player);
                    if (parcel == null || parcel.count() != 80 || state.count(soup).intValueExact() != 50) {
                        throw new IllegalStateException("Bulk food drop failed");
                    }
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_F);
                    advance();
                }
            }
            case 39 -> {
                if (ticks == 32) {
                    if (state.count(soup).intValueExact() != 130 || GroundParcel.nearest(mc.player) != null) {
                        throw new IllegalStateException("Bulk pickup did not return soup to the exclusive food store");
                    }
                    MealNetwork.send(MealNetwork.Action.SHOWCASE, specimenSlot());
                    advance();
                }
            }
            case 40 -> {
                if (ticks == 4) {
                    if (!ClientShowcase.visible(mc.player)) throw new IllegalStateException("Showcase did not start");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                }
                if (ticks == 15) {
                    screenshot(mc, "backpack-showcase.png");
                    MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
                }
                if (ticks == 30) {
                    if (ClientShowcase.visible(mc.player)) throw new IllegalStateException("Showcase did not stow");
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    command(mc, "summon minecraft:item ~0.8 ~0.12 ~ {Item:{id:\"xbgd:shore_crab_specimen\",count:1,components:{\"minecraft:custom_data\":{size:1560}}}}");
                    command(mc, "summon minecraft:item ~-1.45 ~0.12 ~ {Item:{id:\"xbgd:sea_tongs\",count:1}}");
                    command(mc, "summon minecraft:item ~ ~0.12 ~1.1 {Item:{id:\"xbgd:mushroom_soup\",count:3}}");
                    command(mc, "summon minecraft:item ~1.8 ~0.12 ~ {Item:{id:\"xbgd:shore_crab_specimen\",count:1,components:{\"minecraft:custom_data\":{size:1690}}}}");
                    stage = 51;
                    ticks = 0;
                }
            }
            case 140 -> {
                if (Boolean.getBoolean("xbgd.treeSidebarSmoke")) {
                    checkTreeSidebar(mc);
                    return;
                }
                if(ticks==20) mc.setScreen(new BackpackScreen());
                if(mc.screen instanceof BackpackScreen bag) {
                    int left=bag.width-bag.panelWidth(), x=left+6+(bag.panelWidth()-34)/8;
                    int y=28+(bag.height-53)/18;
                    if(ticks==40) {
                        screenshot(mc,"food-art-grid.png");
                        bag.mouseClicked(x,y,0);
                        bag.mouseReleased(x,y,0);
                    }
                    if(ticks==52) screenshot(mc,"food-art-side.png");
                    if(ticks==54 && Boolean.getBoolean("xbgd.detailCompare")) {
                        int next=x+(bag.panelWidth()-34)/4;
                        bag.mouseClicked(next,y,0);
                        bag.mouseReleased(next,y,0);
                    }
                    if(ticks==64) {
                        if (Boolean.getBoolean("xbgd.foodDetailsSmoke")) screenshot(mc, "food-details-sidebar.png");
                        bag.mouseClicked(left-66,Math.max(28,(bag.height-197)/2)+118,0);
                    }
                    if(ticks==71) {
                        screenshot(mc,"food-art-details.png");
                        if (Boolean.getBoolean("xbgd.foodDetailsSmoke")) {
                            checkFoodDetailsLanguage(mc);
                            checkFoodDetails(bag, false);
                            clickFoodDetailsToggle(bag);
                        }
                    }
                    if (ticks == 74 && Boolean.getBoolean("xbgd.foodDetailsSmoke")) {
                        screenshot(mc, "food-details-expanded.png");
                        checkFoodDetails(bag, true);
                    }
                    if (ticks == 75 && Boolean.getBoolean("xbgd.foodDetailsSmoke")) {
                        screenshot(mc, "food-details-scrolled.png");
                        clickFoodDetailsToggle(bag);
                    }
                    if (ticks == 77 && Boolean.getBoolean("xbgd.foodDetailsSmoke")) {
                        checkFoodDetails(bag, false);
                        clickFoodDetailsToggle(bag);
                        bag.mouseClicked(0, 0, 0);
                    }
                    if (ticks == 84 && Boolean.getBoolean("xbgd.foodDetailsSmoke")) {
                        bag.mouseClicked(left-66,Math.max(28,(bag.height-197)/2)+118,0);
                    }
                    if (ticks == 91 && Boolean.getBoolean("xbgd.foodDetailsSmoke")) {
                        checkFoodDetails(bag, false);
                        LogUtils.getLogger().info("XBGD food details smoke passed (zh_cn): localized text, collapse, toggle, scroll and reopen");
                        stage = -1;
                        mc.stop();
                        return;
                    }
                }
                if (Boolean.getBoolean("xbgd.foodDetailsSmoke")) break;
                if(ticks==72 || ticks==98) {
                    mc.setScreen(null);
                    var item=ticks==72 ? Xbgd.MANGO.get() : Xbgd.SOUP.get();
                    ClientShowcase.sync(new MealNetwork.ShowcaseMotion(mc.player.getId(),-1,new ItemStack(item),
                            64,mc.level.getGameTime(),Showcase.DRAW_PHASE,0));
                }
                if(ticks==95) screenshot(mc,"food-art-mango-hand.png");
                if(ticks==121) screenshot(mc,"food-art-soup-hands.png");
                if(ticks==126) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                if(ticks==142) screenshot(mc,"food-art-soup-front.png");
                if(ticks==146 && Boolean.getBoolean("xbgd.soupSteamSmoke")){
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    ClientShowcase.sync(new MealNetwork.ShowcaseMotion(mc.player.getId(),-1,
                            ItemStack.EMPTY,0,mc.level.getGameTime(),Showcase.DRAW_PHASE,0));
                    mc.player.setXRot(44);
                    command(mc,"summon xbgd:ground_parcel ~ ~ ~1.65 {Decoration:1b,VisualSurface:1b,Items:[{id:\"xbgd:mushroom_soup\",count:1}]}");
                    command(mc,"summon xbgd:ground_parcel ~0.6 ~ ~1.65 {Decoration:1b,VisualSurface:1b,Items:[{id:\"xbgd:apple\",count:1}]}");
                }
                if(ticks==164 && Boolean.getBoolean("xbgd.soupSteamSmoke")){
                    var dishes=mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(4),
                            parcel->parcel.decoration() && parcel.display().is(Xbgd.SOUP.get()));
                    if(dishes.isEmpty())throw new IllegalStateException("Missing soup decoration");
                    screenshot(mc,"food-art-soup-placed.png");
                    LogUtils.getLogger().info("XBGD mushroom soup render smoke passed");
                    stage=-1;mc.stop();
                }
                if(ticks==146) {
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    if(Boolean.getBoolean("xbgd.soupSteamSmoke")) {
                        return;
                    } else if(Boolean.getBoolean("xbgd.heldBiteSmoke")) {
                        mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                        var server = mc.getSingleplayerServer();
                        var id = mc.player.getUUID();
                        server.execute(() -> {
                            var player = server.getPlayerList().getPlayer(id);
                            Xbgd.store(player,Xbgd.state(player),List.of(new ItemStack(Xbgd.MANGO.get(),49)));
                            Showcase.start(player,mangoSlot(Xbgd.backpack(player)));
                        });
                        stage=143;
                        ticks=0;
                    } else if(Boolean.getBoolean("xbgd.sliderSmoke")) {
                        mc.setScreen(new BackpackScreen());
                        stage=142;
                        ticks=0;
                    } else if(Boolean.getBoolean("xbgd.pouchSmoke")) {
                        mc.setScreen(new BackpackScreen());
                        stage=141;
                        ticks=0;
                    } else if (Boolean.getBoolean("xbgd.soupArtSmoke")) {
                        mc.setScreen(new BackpackScreen());
                        stage=144;
                        ticks=0;
                    } else mc.stop();
                }
            }
            case 146 -> {
                if (Boolean.getBoolean("xbgd.cupPoseSmoke") && ticks >= 43) {
                    boolean glass = ticks >= 83;
                    if (ticks == 43 || ticks == 83) {
                        mc.setScreen(null);
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id(
                                glass ? "dish_standalone_64392" : "dish_recipe_60"));
                        ClientShowcase.sync(new MealNetwork.ShowcaseMotion(mc.player.getId(),0,new ItemStack(item),
                                1,mc.level.getGameTime(),Showcase.DRAW_PHASE,0));
                    }
                    if (ticks == 63 || ticks == 103) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    if (ticks == 60 || ticks == 100 || ticks == 78 || ticks == 118)
                        screenshot(mc,"cup-"+(glass ? "glass" : "handle")+"-"
                                +(mc.options.getCameraType().isFirstPerson() ? "first" : "front")+".png");
                    if (ticks == 123) {
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        mc.stop();
                    }
                    return;
                }
                if (ticks==12) openCreativeTab((CreativeModeInventoryScreen)mc.screen);
                if (ticks==18 || ticks==26 || ticks==34) {
                    var screen=(CreativeModeInventoryScreen)mc.screen;
                    int group=ticks==18 ? 1 : ticks==26 ? 2 : 6;
                    var click=new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(
                            screen,screen.getGuiLeft()-10,screen.getGuiTop()+12+18*group,0);
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(click);
                    var items=screen.getMenu().items;
                    if (!click.isCanceled() || items.size() != (group==1 ? 171 : group==2 ? 5 : 1)
                            || items.stream().noneMatch(s -> s.is(group==6 ? Xbgd.TONGS.get() : Xbgd.MANGO.get())))
                        throw new IllegalStateException("Creative category " + group + " has " + items.size() + " items");
                }
                if (ticks==23 || ticks==32 || ticks==40) screenshot(mc, "food-category-"+ticks+".png");
                if (ticks==42) {
                    ClientBackpack.switchTo(true);
                    mc.setScreen(null);
                    if (mc.getSingleplayerServer().getCommands().getDispatcher().getRoot().getChild("xbgd") != null)
                        throw new IllegalStateException("Obsolete command still registered");
                }
                if (ticks==43 || ticks==69 || ticks==95) {
                    String id=ticks==43 ? "dish_recipe_60" : ticks==69 ? "dish_recipe_166" : "dish_recipe_31";
                    var stack=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id(id)));
                    ClientShowcase.sync(new MealNetwork.ShowcaseMotion(mc.player.getId(),0,stack,1,
                            mc.level.getGameTime(),Showcase.DRAW_PHASE,0));
                }
                if (ticks==64 || ticks==89 || ticks==118) screenshot(mc, "food-bedrock-"+ticks+".png");
                if (ticks==123) {
                    LogUtils.getLogger().info("XBGD food categories and models passed");
                    mc.stop();
                }
            }
            case 145 -> {
                if (ticks == 15) MealNetwork.send(MealNetwork.Action.SHOWCASE, specimenSlot());
                if (ticks == 19) screenshot(mc, "specimen-first-draw.png");
                if (ticks == 38 || ticks == 60) {
                    if (!ClientShowcase.visible(mc.player)) throw new IllegalStateException("Specimen not displayed");
                    screenshot(mc, "specimen-first-" + mc.player.getMainArm().name().toLowerCase(java.util.Locale.ROOT) + ".png");
                }
                if (ticks == 40 || ticks == 62) mc.player.setMainArm(mc.player.getMainArm().getOpposite());
                if (ticks == 65) MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
                if (ticks == 70) screenshot(mc, "specimen-first-stow.png");
                if (ticks == 85) {
                    if (ClientShowcase.visible(mc.player)) throw new IllegalStateException("Specimen not stowed");
                    LogUtils.getLogger().info("XBGD specimen view passed");
                    mc.stop();
                }
            }
            case 144 -> {
                if (ticks == 15) command(mc, "petitplanet_coin add @s 3766");
                if (ticks == 29 || ticks == 69) {
                    int shown = CoinCounter.displayed(state.coins(), net.minecraft.Util.getMillis());
                    boolean adding = ticks == 29;
                    if (shown <= (adding ? 0 : 3666) || shown >= 3766)
                        throw new IllegalStateException("Expected intermediate coin balance, got " + shown);
                    screenshot(mc, adding ? "coin-adding.png" : "coin-removing.png");
                }
                if (ticks == 55) {
                    if (state.coins() != 3766) throw new IllegalStateException("Credit failed");
                    command(mc, "petitplanet_coin remove @s 100");
                }
                if (ticks == 91) command(mc, "petitplanet_coin remove @s 4000");
                if (ticks == 102 && mc.screen instanceof BackpackScreen bag) {
                    if (CoinCounter.displayed(state.coins(), net.minecraft.Util.getMillis()) != 3666 || state.coins() != 3666)
                        throw new IllegalStateException("Incorrect final coin balance");
                    screenshot(mc, "coin-wallet.png");
                }
                if (ticks == 107 && mc.screen instanceof BackpackScreen bag) {
                    int balance = CoinCounter.displayed(state.coins(), net.minecraft.Util.getMillis());
                    int badgeWidth = Math.min(Math.max(41, 19 + mc.font.width(Integer.toString(balance))),
                            Math.max(22, bag.panelWidth() - 48));
                    bag.mouseClicked(bag.width - 46 - badgeWidth / 2.0, 12, 0);
                }
                if (ticks == 114 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "coin-details.png");
                    bag.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);
                }
                if (ticks == 120 && mc.screen instanceof BackpackScreen bag) {
                    bag.mouseClicked(bag.width - 15, 12, 0);
                }
                if (ticks == 126) {
                    if (mc.screen != null) throw new IllegalStateException("Backpack close failed");
                    mc.setScreen(new BackpackScreen());
                    command(mc, "scoreboard objectives add wallet dummy");
                    command(mc, "execute store result score @s wallet run petitplanet_coin test @s");
                    command(mc, "execute if score @s wallet matches 3666 run petitplanet_coin reset @s");
                }
                if (ticks == 160) {
                    command(mc, "execute store result score @s wallet run petitplanet_coin test @s");
                }
                if (ticks == 166) {
                    if (state.coins() != 0 || CoinCounter.displayed(state.coins(), net.minecraft.Util.getMillis()) != 0)
                        throw new IllegalStateException("Wallet query/reset failed");
                    LogUtils.getLogger().info("XBGD wallet smoke passed");
                    if (Boolean.getBoolean("xbgd.soupArtSmoke")) {
                        ClientBackpack.switchTo(false);
                        stage=146;
                        ticks=0;
                    } else mc.stop();
                }
            }
            case 160 -> {
                if (ticks == 20) {
                    dialogStock = state.count(soup);
                    MealNetwork.send(MealNetwork.Action.EAT_ITEM, soup.slotId());
                }
                if (ticks == 70 || ticks == 140) {
                    boolean cancel = ticks == 70;
                    if (!(mc.screen instanceof ClientDialogScreen screen))
                        throw new IllegalStateException("Missing food dialog");
                    if (cancel) screenshot(mc, "meal-dialog-confirmation.png");
                    double x = screen.width * .69, y = screen.height * (cancel ? .64 : .57);
                    screen.mouseClicked(x, y, 0);
                    screen.mouseReleased(x, y, 0);
                    if (mc.screen != null) throw new IllegalStateException("Dialog option missed");
                }
                if (ticks == 85) {
                    if (!dialogStock.equals(state.count(soup))) throw new IllegalStateException("Cancel consumed soup");
                    MealNetwork.send(MealNetwork.Action.EAT_ITEM, soup.slotId());
                }
                if (ticks == 155) {
                    if (!dialogStock.subtract(java.math.BigInteger.ONE).equals(state.count(soup)))
                        throw new IllegalStateException("Confirm must consume one soup");
                    LogUtils.getLogger().info("XBGD food dialog smoke passed");
                    mc.stop();
                }
            }
            case 143 -> {
                if (ticks==19) screenshot(mc,"held-mango-rest.png");
                if (ticks==20) {
                    int slot=mangoSlot(MealNetwork.clientBackpack);
                    MealNetwork.send(MealNetwork.Action.EAT_HELD,slot);
                }
                if (ticks==25) screenshot(mc,"held-mango-bite.png");
                if (ticks==42) {
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    MealNetwork.send(MealNetwork.Action.SHOWCASE,-1);
                }
                if (ticks==60) screenshot(mc,"held-soup-rest.png");
                if (ticks==61) MealNetwork.send(MealNetwork.Action.EAT_HELD,-1);
                if (ticks==66 && mc.screen instanceof ClientDialogScreen)
                    {mc.setScreen(null); MealNetwork.send(MealNetwork.Action.CONFIRM_EAT,MealState.Meal.MUSHROOM_SOUP.ordinal());}
                if (ticks==70) screenshot(mc,"held-soup-bite.png");
                if (ticks==90) {
                    if (MealNetwork.clientState.count(MealState.Meal.MUSHROOM_SOUP).intValue()!=63
                            || !ClientShowcase.holdingEdible(mc.player)) throw new IllegalStateException("Held soup consumption failed");
                    mc.stop();
                }
            }
            case 142 -> {
                if (!(mc.screen instanceof BackpackScreen bag)) break;
                int left = bag.width - bag.panelWidth();
                int first = left + 6 + (bag.panelWidth()-34)/8;
                int row = 28 + (bag.height-53)/18;
                int top = Math.max(28,(bag.height-198)/2);
                if (ticks == 12) {
                    bag.mouseClicked(first,row,0);
                    bag.mouseReleased(first,row,0);
                }
                if (ticks == 24) bag.mouseClicked(left-65,top+161,0);
                if (ticks == 38) screenshot(mc,"quantity-min.png");
                if (ticks == 40) bag.mouseClicked(left-66,top+138,0);
                if (ticks == 45) screenshot(mc,"quantity-mid.png");
                if (ticks == 48) {
                    bag.mouseDragged(left,top+138,0,66,0);
                    bag.mouseReleased(left,top+138,0);
                }
                if (ticks == 54) screenshot(mc,"quantity-max.png");
                if (ticks == 58) mc.stop();
            }
            case 141 -> {
                if (!(mc.screen instanceof BackpackScreen bag)) break;
                int left=bag.width-bag.panelWidth();
                int x=left+6+(bag.panelWidth()-34)/8, y=28+(bag.height-53)/18;
                if (ticks==12 || ticks==45) bag.mouseClicked(20,bag.height-19,0);
                if (ticks==20) {
                    bag.mouseClicked(x,y,0);
                    bag.mouseReleased(x,y,0);
                }
                if (ticks==30) {
                    if (state.slot(0) == null) throw new IllegalStateException("Tapping a meal did not fill the pouch");
                    if (Boolean.getBoolean("xbgd.pouchDetailsSmoke")) {
                        bag.mouseClicked(x, y, 0);
                        bag.mouseDragged(x, y + 20, 0, 0, 20);
                        bag.mouseReleased(x, y + 20, 0);
                    }
                }
                if (ticks==38) {
                    if (state.slot(0)==null) throw new IllegalStateException("Carry action did not fill the pouch");
                    screenshot(mc,"pouch-open.png");
                    if (Boolean.getBoolean("xbgd.pouchDetailsSmoke")) {
                        int w = Math.min(138, Math.max(70, bag.width - bag.panelWidth() - 12));
                        tap(bag, (int) pouchField(bag, "detailLeft") + w / 2,
                                (int) pouchField(bag, "detailBottom") - 11);
                        if ((long) pouchField(bag, "infoOpened") < 0 || (boolean) pouchField(bag, "infoExpanded"))
                            throw new IllegalStateException("Carried meal details did not open collapsed");
                    }
                }
                if (ticks==44 && Boolean.getBoolean("xbgd.pouchDetailsSmoke")) {
                    screenshot(mc,"pouch-food-details.png");
                    LogUtils.getLogger().info("XBGD pouch details smoke passed");
                    stage = -1;
                    mc.stop();
                }
                if (ticks==53) screenshot(mc,"pouch-closed.png");
                if (ticks==55) bag.mouseClicked(left+50,bag.height-15,0);
                if (ticks==66) screenshot(mc,"pouch-sort-overlay.png");
                if (ticks==68) bag.mouseClicked(left+50,bag.height-15,0);
                if (ticks==75) bag.mouseClicked(left+16,bag.height-15,0);
                if (ticks==87) screenshot(mc,"pouch-filter-overlay.png");
                if (ticks==90) {
                    var server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    server.execute(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        Xbgd.store(player, Xbgd.state(player), List.of(new ItemStack(Xbgd.MANGO.get())));
                    });
                    mc.setScreen(new MealScreen());
                }
                if (ticks==103) {
                    tap(bag, x, y);
                }
                if (ticks==111) {
                    if (state.firstCarried()!=0) throw new IllegalStateException("Tapping the carried meal did not remove it");
                    MealNetwork.send(MealNetwork.Action.CARRY, mangoSlot(MealNetwork.clientBackpack));
                }
                if (ticks==124) {
                    if (state.firstCarried()!=mangoSlot(MealNetwork.clientBackpack))
                        throw new IllegalStateException("Fruit not carried");
                    tap((MealScreen)bag,x,y);
                }
                if (ticks==132) {
                    if (state.slot(1)==null) throw new IllegalStateException("Missing second meal");
                    screenshot(mc,"pouch-mixed.png");
                    MealNetwork.send(MealNetwork.Action.EAT,0);
                }
                if (ticks==145) {
                    if (state.strength()!=15 || state.carriedId(0)!=0 || state.firstCarried()!=state.carriedId(1))
                        throw new IllegalStateException("Mixed pouch consumption out of order");
                    LogUtils.getLogger().info("XBGD mixed pouch passed");
                    if (Boolean.getBoolean("xbgd.stackSmoke")) {
                        for (int n : new int[]{0, 1, 98, 99, 100, 130, 198, 199}) {
                            var total = java.math.BigInteger.valueOf(n);
                            if (BagStacks.slots(total) != (n + 98) / 99
                                    || BagStacks.count(total, 0) != Math.min(n, 99)
                                    || BagStacks.count(total, 1) != Math.clamp(n - 99, 0, 99)
                                    || BagStacks.count(total, 2) != Math.max(n - 198, 0))
                                throw new IllegalStateException("Stack boundary " + n);
                        }
                        var server = mc.getSingleplayerServer();
                        var id = mc.player.getUUID();
                        server.execute(() -> {
                            var player = server.getPlayerList().getPlayer(id);
                            var meals = Xbgd.state(player);
                            for (var meal : MealState.Meal.values()) meals.subtract(meal, Integer.MAX_VALUE);
                            meals.add(soup, 130);
                            Xbgd.commit(player, meals);
                        });
                        mc.setScreen(new BackpackScreen());
                        stage = 175;
                        ticks = 0;
                        return;
                    }
                    mc.stop();
                }
            }
            case 182 -> checkLandCreature(mc);
            case 181 -> {
                if (ticks < 38) return;
                int slot=ticks>=151 ? 0 : mangoSlot(MealNetwork.clientBackpack);
                if (ticks==38) {
                    var entry=MealNetwork.clientBackpack.get(slot);
                    if (entry==null || Xbgd.storedStrength(entry.stack())!=15) throw new IllegalStateException("Crop strength");
                    var fruit = ClientParcels.Box.forItem(entry.stack());
                    var crab = ClientParcels.Box.forItem(new ItemStack(Xbgd.SPECIMEN.get()));
                    var looseCrab = ClientParcels.Box.forItem(new ItemStack(Xbgd.SPECIMEN_V2.get()));
                    var tool = ClientParcels.Box.forItem(new ItemStack(Xbgd.TONGS.get()));
                    if (ClientParcels.showsName(true, false, fruit) || !ClientParcels.showsName(true, true, fruit)
                            || ClientParcels.showsName(false, true, fruit) || ClientParcels.showsName(false, true, looseCrab)
                            || ClientParcels.showsName(false, false, tool) || !ClientParcels.showsName(false, false, crab))
                        throw new IllegalStateException("Incorrect decoration or dropped parcel label");
                    ClientPlacement.start(slot,entry.stack());
                    ClientPlacement.key(81,1);
                }
                if(ticks==45) {
                    var t=ClientPlacement.target();
                    if(!t.valid() || Math.abs(t.point().x-5)>.34) throw new IllegalStateException("Boundary preview "+t);
                    releasePosition=t.point();
                    screenshot(mc,"placement-crop-valid.png");
                    ClientPlacement.key(70,1);
                }
                if(ticks==65) {
                    if(!ClientPlacement.active() || MealNetwork.clientBackpack.get(slot).count()!=3
                            || mc.level.getEntitiesOfClass(GroundParcel.class,new AABB(releasePosition,releasePosition).inflate(.25))
                            .stream().filter(p -> p.display().is(Xbgd.MANGO.get()) && p.count()==1).count()!=1)
                        throw new IllegalStateException("Placement active="+ClientPlacement.active()+" stock="+MealNetwork.clientBackpack.get(slot).count()
                                +" parcels="+mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(5)).size());
                    var server=mc.getSingleplayerServer();
                    var id=mc.player.getUUID();
                    server.execute(() -> {
                        var player=server.getPlayerList().getPlayer(id);
                        var tomato=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id("tomato")),10);
                        Xbgd.store(player,Xbgd.state(player),List.of(tomato));
                        int source=0;
                        for (var entry:Xbgd.backpack(player).entries()) if (entry.stack().is(tomato.getItem())) source=entry.slot();
                        // Aim straight down at nine contiguous thirds, then at the center tomato's top.
                        for(int i=0;i<10;i++) {
                            int cell=i==9?4:i;
                            double x=8+(cell%3)/3d,z=8+(cell/3)/3d;
                            player.connection.teleport(x,181,z,0,90);
                            var target=Placement.target(player,tomato);
                            double expectedY=180+(i==9 ? DecorationSize.of(tomato).height():0);
                            if(!target.valid() || target.point().distanceToSqr(new Vec3(x,expectedY,z))>.0001)
                                throw new IllegalStateException("Tomato grid/stack cell "+i+": "+target);
                            Placement.confirm(player,new Placement.Request(source,target.point(),0));
                        }
                        if(Xbgd.backpack(player).get(source)!=null) throw new IllegalStateException("Tomato stock not consumed");
                        player.connection.teleport(5.5,180,3,0,37);
                    });
                    command(mc,"setblock 5 180 4 oak_fence");
                    command(mc,"tp @s 5.5 180 3 0 37");
                }
                if(ticks==80) {
                    if(ClientPlacement.target().valid()) throw new IllegalStateException("Fence side preview green");
                    ClientPlacement.key(70,1);
                }
                if(ticks==88) screenshot(mc,"placement-crop-blocked.png");
                if(ticks==95) {
                    ClientPlacement.key(256,1);
                    if(ClientPlacement.active() || MealNetwork.clientBackpack.get(slot).count()!=3)
                        throw new IllegalStateException("Invalid placement or cancellation consumed inventory");
                    command(mc,"petitplanet_toast @s top|center 0 40 摆放测试");
                    MealNetwork.drop(slot,0,2);
                }
                if(ticks==110) {
                    if(MealNetwork.clientBackpack.get(slot).count()!=1 || ClientParcels.active(mc.player)
                            || mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(6))
                            .stream().noneMatch(p -> p.mode()==0 && p.count()==2))
                        throw new IllegalStateException("Instant drop quantity or player lock");
                    command(mc,"setblock 5 180 2 sandstone");
                    command(mc,"tp @s 5.5 181 2.5 0 39");
                    ClientPlacement.start(slot,MealNetwork.clientBackpack.get(slot).stack());
                }
                if(ticks==124) {
                    var target=ClientPlacement.target();
                    var center=new Vec3(5.5,181,4.5);
                    if(!target.valid() || target.point().distanceToSqr(center)>.0001)
                        throw new IllegalStateException("Fence cap preview "+target);
                    screenshot(mc,"placement-fence-top.png");
                    command(mc,"setblock 5 181 4 sandstone");
                }
                if(ticks==134) {
                    if(ClientPlacement.target().valid()) throw new IllegalStateException("Overhang blocks placement ray");
                    command(mc,"setblock 5 181 4 air");
                }
                if(ticks==150) ClientPlacement.key(70,1);
                if(ticks==166) {
                    var center=new Vec3(5.5,181,4.5);
                    if(ClientPlacement.active() || mc.level.getEntitiesOfClass(GroundParcel.class,
                            new AABB(center,center).inflate(.2)).stream().noneMatch(p -> p.position().distanceToSqr(center)<.0001))
                        throw new IllegalStateException("Fence placement not persisted at cap");
                    command(mc,"setblock 5 180 4 air");
                    command(mc,"setblock 2 181 2 stone_slab[type=bottom]");
                    command(mc,"summon xbgd:ground_parcel 2.5 184 2.5 {Decoration:1b,VisualSurface:1b,Items:[{id:\"xbgd:mango\",count:1}]}");
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    command(mc,"give @s xbgd:sea_tongs");
                    keyboard(mc,org.lwjgl.glfw.GLFW.GLFW_KEY_TAB);
                }
                if(ticks==180) {
                    if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Wheel not open");
                    wheelCursor(mc,wheel,wheelIndex(ToolWheel.Tool.HAND));
                }
                if(ticks==188) {
                    assertDecorationAt(mc, new Vec3(5.5,180,4.5));
                    assertDecorationAt(mc, new Vec3(2.5,181.5,2.5));
                    screenshot(mc,"placement-wheel-check.png");
                    mc.setScreen(null);
                    if (!ToolWheel.equip(ToolWheel.Tool.TONGS)) throw new IllegalStateException("Tongs equip failed");
                }
                if(ticks==205) {
                    if (!ClientTongs.equipped(mc.player)) throw new IllegalStateException("Missing first-person tool");
                    screenshot(mc,"placement-tongs-first.png");
                    LogUtils.getLogger().info("XBGD placement HUD and first-person tongs passed");
                    stage=-1;mc.stop();
                }
            }
            case 179 -> {
                String[] operations = {"setmax @s 40 true", "add @s 1", "setmax @s 60", "add @s 7",
                        "remove @s 5", "setmax @s 35 false", "setmax @s 90 false", "add @s 2147483647",
                        "remove @s 2147483647"};
                int[] values = {40, 40, 40, 47, 42, 35, 35, 90, 0};
                int[] limits = {40, 40, 60, 60, 60, 35, 90, 90, 90};
                int i = (ticks - 1) / 10;
                if (ticks % 10 == 1) command(mc, "petitplanet_strength " + operations[i]);
                if (ticks % 10 == 0) {
                    if (state.strength() != values[i] || state.capacity() != limits[i])
                        throw new IllegalStateException("Strength command failed: " + operations[i]);
                    if (i == operations.length - 1) {
                        LogUtils.getLogger().info("XBGD strength commands passed");
                        mc.stop();
                        stage = -1;
                    }
                }
            }
            case 178 -> {
                if (ticks == 2) command(mc, "petitplanet_strength remove @s 2147483647");
                if (ticks == 27) command(mc, "petitplanet_strength add @s 1");
                if (ticks == 34) {
                    if (state.firstCarried() != 0) throw new IllegalStateException("Pouch was not empty");
                    mealKey(true);
                }
                if (ticks == 36) mealKey(false);
                if (ticks == 44) screenshot(mc, "empty-pouch-toast.png");
                if (ticks == 48) mealKey(true);
                if (ticks == 70) {
                    mealKey(false);
                    if (!(mc.screen instanceof MealScreen)) throw new IllegalStateException("Long press failed");
                    LogUtils.getLogger().info("XBGD empty pouch input passed");
                    mc.stop();
                }
            }
            case 177 -> {
                if(ticks==14){
                    var server=mc.getSingleplayerServer();
                    var id=mc.player.getUUID();
                    server.execute(()->GroundParcel.drop(server.getPlayerList().getPlayer(id),
                            List.of(new ItemStack(Xbgd.MANGO.get()))));
                }
                if(ticks==36)command(mc,"tp @s ~1 180 ~-1 -20 28");
                if(ticks==50){
                    if(mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(7)).isEmpty())
                        throw new IllegalStateException("Missing fruit parcel");
                    screenshot(mc,"fruit-parcel.png");
                    command(mc,"petitplanet_dialogv1 @s open {\"speaker\":\"墨尔斯\",\"text\":\"那、万象馆的马桶，\\n也只好拜托<#d8a433>XTDPotato</>……\",\"choices\":[{\"label\":\"做完你的做你的……\",\"next\":\"end\"}]}");
                }
                if(ticks==91){
                    if(!(mc.screen instanceof StoryScreen))throw new IllegalStateException("Single choice did not open");
                    screenshot(mc,"single-choice-fruit.png");mc.stop();
                }
            }
            case 176 -> {
                if(ticks==25){
                    if(!(mc.screen instanceof StoryEditor editor))throw new IllegalStateException("Editor command failed");
                    screenshot(mc,"dialog-editor.png");
                    editor.mouseClicked(editor.width-24,editor.height-17,0);
                    editor.mouseReleased(editor.width-24,editor.height-17,0);
                }
                if(ticks==43){
                    if(!(mc.screen instanceof StoryEditor editor) || !editor.status.startsWith("已保存"))
                        throw new IllegalStateException("Editor save failed");
                    mc.setScreen(null);command(mc,"petitplanet_dialogv1 @s open smoke_story.json");
                }
                if(ticks==82){
                    if(!(mc.screen instanceof StoryScreen screen))throw new IllegalStateException("Saved dialog failed to open");
                    screenshot(mc,"dialog-branches.png");
                    int x=screen.width*2/3,y=screen.height-Math.max(3,screen.height/50)-(int)(screen.height*.25)-39;
                    screen.mouseClicked(x,y,0);screen.mouseReleased(x,y,0);
                }
                if(ticks==115){
                    if(!(mc.screen instanceof StoryScreen screen))throw new IllegalStateException("Branch missing");
                    screen.mouseClicked(10,10,0);screen.mouseReleased(10,10,0);
                }
                if(ticks==128){
                    if(mc.screen instanceof StoryScreen)throw new IllegalStateException("Reward branch did not finish");
                    screenshot(mc,"dialog-reward-affinity.png");
                    command(mc,"petitplanet_affinity @e[tag=dialog_test] hide");
                }
                if(ticks==144){LogUtils.getLogger().info("XBGD story smoke passed");mc.stop();}
            }
            case 175 -> {
                if (ticks == 20) {
                    screenshot(mc, "backpack-stacks-99-31.png");
                    MealNetwork.drop(soup.slotId(), 1, 32);
                }
                if (ticks == 32) {
                    if (state.count(soup).intValueExact() != 130) throw new IllegalStateException("Tail exceeded");
                    MealNetwork.drop(soup.slotId(), 1, 31);
                }
                if (ticks == 56) {
                    if (state.count(soup).intValueExact() != 99) throw new IllegalStateException("Tail drop failed");
                    LogUtils.getLogger().info("XBGD 99-stack and tail drop passed");
                    mc.stop();
                }
            }
            case 130 -> {
                if (ticks == 70) {
                    var parcels = mc.level.getEntitiesOfClass(GroundParcel.class, mc.player.getBoundingBox().inflate(8));
                    if (parcels.size() != 3 || parcels.stream().anyMatch(p ->
                            Math.abs(p.getX()-Math.floor(p.getX())-.5) > .001 ||
                            Math.abs(p.getZ()-parcelTestZ-1.5) > .001 || Math.abs(p.getYRot()) > .01))
                        throw new IllegalStateException("Parcel placement or yaw mismatch " + parcels.stream().map(p -> p.position()+"/"+p.getYRot()).toList());
                    screenshot(mc, "creature-parcels-front.png");
                }
                if (ticks == 73) {
                    if (!PlanetSettings.detailedItemModels()) throw new IllegalStateException("Expected default detailed parcels");
                    checkParcelModels(mc, true);
                    var settings = new PlanetSettings(null);
                    mc.setScreen(settings);
                    pressItemStyle(settings);
                    mc.setScreen(null);
                    checkParcelModels(mc, false);
                }
                if (ticks == 80) screenshot(mc, "creature-parcels-mc.png");
                if (ticks == 82) command(mc, "tp @s " + (parcelTestX+2.3) + " 200 " + (parcelTestZ+4.7) + " 151 23");
                if (ticks == 110) screenshot(mc, "creature-parcels-reverse.png");
                if (ticks == 130) {
                    mc.options.hideGui = false;
                    LogUtils.getLogger().info("XBGD parcel placement smoke passed");
                    mc.stop();
                }
            }
            case 113 -> {
                if (mc.screen != null && mc.screen.getClass().getName().endsWith(".QuestGenerateScreen"))
                    mc.setScreen(null);
                int empty = wheelIndex(ToolWheel.Tool.EMPTY);
                if (ticks == 30) {
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                }
                if (ticks == 42 || ticks == 49) {
                    var wheel = (ToolWheelScreen) mc.screen;
                    wheel.mouseMoved(wheel.width / 2.0 - 9, wheel.height / 2.0 - 3);
                    if (wheel.hoveredSlot() != -1) throw new IllegalStateException("Inner ring selected a slot");
                    if (ticks == 49) screenshot(mc, "wheel-inner-pointer.png");
                }
                if (ticks == 54) {
                    var wheel = (ToolWheelScreen) mc.screen;
                    wheel.mouseClicked(wheel.slotX(empty), wheel.slotY(empty), 0);
                    wheel.mouseReleased(wheel.slotX(empty), wheel.slotY(empty), 0);
                }
                if (ticks == 69) {
                    if (mc.screen != null || mc.player.getMainHandItem().isEmpty())
                        throw new IllegalStateException("Empty slot stowed pickaxe");
                    mc.player.getInventory().selected = 0;
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                }
                if (ticks == 81) {
                    var wheel = (ToolWheelScreen) mc.screen;
                    wheel.mouseMoved(wheel.slotX(empty), wheel.slotY(empty));
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                }
                if (ticks == 96) {
                    if (mc.screen != null || mc.player.getMainHandItem().isEmpty())
                        throw new IllegalStateException("Held Tab empty slot stowed pickaxe");
                    LogUtils.getLogger().info("XBGD empty wheel PASSED");
                    stage = -1;
                    mc.stop();
                }
            }
            case 112 -> {
                if (mc.screen != null && mc.screen.getClass().getName().endsWith(".QuestGenerateScreen"))
                    mc.setScreen(null);
                if (ticks == 12) {
                    MealNetwork.send(MealNetwork.Action.EAT_ITEM, -1);
                    for (var entry : MealNetwork.clientBackpack.entries())
                        if (entry.stack().is(Xbgd.TONGS.get())) MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, entry.slot());
                }
                if (ticks == 22) command(mc, "summon xbgd:shore_crab ~ ~ ~2");
                var crab = nearbyCrab(mc);
                if (ticks > 28 && ticks < 87 && (crab == null || crab.isFleeing()))
                    throw new IllegalStateException("Calm approach failed at " + ticks);
                if (ticks == 43) mc.options.keyShift.setDown(true);
                if (ticks == 48 || ticks == 63 || ticks == 91) mc.options.keyUp.setDown(true);
                if (ticks == 54 || ticks == 69 || ticks == 103) mc.options.keyUp.setDown(false);
                if (ticks == 55 || ticks == 76 || ticks == 87)
                    command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1] run tp @s ~ ~ ~-2.8 0 25");
                if (ticks == 57) mc.options.keyShift.setDown(false);
                if (ticks == 59) attackKey(mc, true);
                if (ticks == 73) MealNetwork.send(MealNetwork.Action.CANCEL, 0);
                if (ticks >= 91 && ticks <= 100) mc.player.setSprinting(true);
                if (ticks >= 91 && crab != null && crab.isFleeing()) checkedLateLock = true;
                if (ticks == 125) {
                    if (!checkedLateLock || crab == null || crab.isFleeing())
                        throw new IllegalStateException("Rush or settle failed: " + checkedLateLock);
                    LogUtils.getLogger().info("XBGD shore approach PASSED");
                    mc.stop();
                    stage = -1;
                }
            }
            case 101 -> {
                if (mc.screen != null && mc.screen.getClass().getName().endsWith(".QuestGenerateScreen"))
                    mc.setScreen(null);
                if (ticks == 12) {
                    command(mc, "summon item ~-1 ~0.1 ~ {Item:{id:\"xbgd:apple\",count:3}}");
                    command(mc, "summon item ~1 ~0.1 ~ {Item:{id:\"xbgd:mushroom_soup\",count:2}}");
                    command(mc, "summon item ~ ~0.1 ~2 {Item:{id:\"xbgd:plum\",count:1}}");
                }
                if (ticks == 35) mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), 70, 0, 1, 0);
                if (ticks == 58) mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), 70, 0, 0, 0);
                if (ticks == 80) {
                    long apples = 0;
                    for (var entry : MealNetwork.clientBackpack.entries()) {
                        if (entry.stack().getDescriptionId().endsWith(".apple")) apples += entry.count();
                    }
                    var remaining = mc.level.getEntitiesOfClass(GroundParcel.class, mc.player.getBoundingBox().inflate(3));
                    if (apples != 3 || state.count(soup).intValue() != 2 || remaining.size() != 1
                            || !remaining.getFirst().display().getDescriptionId().endsWith(".plum"))
                        throw new IllegalStateException("Batch: apples=" + apples + " soup=" + state.count(soup)
                                + " remaining=" + remaining.size() + " screen=" + mc.screen);
                    var server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    server.execute(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        var meals = Xbgd.state(player);
                        for (var meal : MealState.Meal.values()) meals.add(meal, 3);
                        Xbgd.commit(player, meals);
                    });
                }
                if (ticks == 100) mc.setScreen(new BackpackScreen());
                if (ticks == 119 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "catalog-first-36.png");
                }
                if (ticks >= 120 && ticks < 170 && mc.screen instanceof BackpackScreen bag)
                    bag.mouseScrolled(bag.width-52, bag.height/2, 0, -10);
                if (ticks == 170 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "catalog-last-page.png");
                    mc.setScreen(null);
                    var gold = java.util.Arrays.stream(MealState.Meal.values()).filter(m -> m.quality == 4).findFirst().orElseThrow();
                    MealNetwork.send(MealNetwork.Action.CARRY, gold.ordinal());
                    MealNetwork.send(MealNetwork.Action.EAT, 0);
                }
                if (ticks == 190) {
                    var next = state.nextMeal();
                    if (next == null || next.quality != 4 || state.strength() != next.strength || state.count(next).intValue() != 2)
                        throw new IllegalStateException("Gold meal quick-eat failed");
                    LogUtils.getLogger().info("XBGD catalog smoke PASSED");
                    mc.stop();
                    stage = -1;
                }
            }
            case 211 -> {
                if(ticks==8) {
                    var server=mc.getSingleplayerServer();
                    var id=mc.player.getUUID();
                    server.execute(()->{
                        var p=server.getPlayerList().getPlayer(id);
                        var rice=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id("plant_24")));
                        Xbgd.store(p,Xbgd.state(p),List.of(rice.copyWithCount(2)));
                        if (!GroundParcel.drop(p,List.of(rice)) || !GroundParcel.drop(p,List.of(new ItemStack(Xbgd.SPECIMEN.get()))))
                            throw new IllegalStateException("Could not spawn backpack drops");
                    });
                }
                if(ticks==25) {
                    var parcels=mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(4));
                    if(parcels.size()!=2) throw new IllegalStateException("Missing test drops");
                    for(var parcel:parcels) {
                        boolean centered=parcel.getX()==Math.floor(parcel.getX())+.5 && parcel.getZ()==Math.floor(parcel.getZ())+.5;
                        if(centered==GroundParcel.loose(parcel.display())) throw new IllegalStateException("Wrong drop position");
                    }
                    for(String key:List.of("plant_22","plant_24","cactus_fruit")){
                        var stack=new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id(key)));
                        if(Xbgd.storedStrength(stack)!=(key.equals("cactus_fruit")?15:0) || ItemInfo.of(stack).description().isBlank())
                            throw new IllegalStateException("Plant actions or metadata: "+key);
                    }
                    mc.setScreen(new BackpackScreen());
                }
                if(ticks==40 && mc.screen instanceof BackpackScreen bag){
                    int gap=Math.clamp((bag.height-56)/6,13,25);
                    bag.mouseClicked(bag.width-15,bag.height/2-gap*5/2+gap,0);
                }
                if(ticks==50 && mc.screen instanceof BackpackScreen bag) {
                    int x=bag.width-bag.panelWidth()+6+(bag.panelWidth()-34)/8, y=28+bag.stride()/2;
                    bag.mouseClicked(x,y,0);
                    bag.mouseReleased(x,y,0);
                }
                if(ticks==67){
                    screenshot(mc,"plant-rice-actions.png");
                    LogUtils.getLogger().info("XBGD plant catalogue and drop positions passed");
                    mc.stop();stage=-1;
                }
            }
            case 210 -> {
                if(ticks==12) {
                    screenshot(mc,"pickup-settings.png");
                    settingsButton(mc,"拾取调试").onPress();
                    settingsButton(mc,"复位").onPress();
                }
                if(ticks==20) {
                    screenshot(mc,"pickup-radius.png");
                    var slider=mc.screen.children().stream().filter(net.minecraft.client.gui.components.AbstractSliderButton.class::isInstance)
                            .map(net.minecraft.client.gui.components.AbstractSliderButton.class::cast).findFirst().orElseThrow();
                    slider.mouseClicked(slider.getX()+1,slider.getY()+8,0);
                    slider.mouseReleased(slider.getX()+1,slider.getY()+8,0);
                    settingsButton(mc,"复位").onPress();
                    settingsButton(mc,"完成").onPress();
                }
                if(ticks==32) {
                    if(PickupRange.radius(mc.player)!=2.0) throw new IllegalStateException("Default pickup radius or sync failed");
                    dialogStock=state.count(soup);
                    putTestSoup(mc,2.0);
                    putTestSoup(mc,2.05);
                }
                if(ticks==45 || ticks==99) mc.keyboardHandler.keyPress(mc.getWindow().getWindow(),70,0,1,0);
                if(ticks==49) screenshot(mc,"pickup-keycap-16.png");
                if(ticks==69 || ticks==123) mc.keyboardHandler.keyPress(mc.getWindow().getWindow(),70,0,0,0);
                if(ticks==85 || ticks==140) {
                    int expected=ticks==85?1:3;
                    var remaining=mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(2));
                    if(!state.count(soup).equals(dialogStock.add(BigInteger.valueOf(expected))) || remaining.size()!=1
                            || GroundParcel.canBatchPickUp(mc.player) || mc.player.getInventory().items.stream().anyMatch(GroundParcel::belongs))
                        throw new IllegalStateException("Hold F regression: expected "+expected+" stored, count="+state.count(soup)+" remaining="+remaining.size());
                    if(ticks==85) {
                        putTestSoup(mc,1.8);
                        putTestSoup(mc,-2.0);
                    } else {
                        mc.setScreen(new PlanetSettings(null));
                        settingsButton(mc,"拾取调试").onPress();
                        settingsButton(mc,"复位").onPress();
                        settingsButton(mc,"对话编辑器").onPress();
                    }
                }
                if(ticks==157) {
                    if(!(mc.screen instanceof StoryEditor)) throw new IllegalStateException("Editor entry failed");
                    LogUtils.getLogger().info("XBGD pickup range settings and single/multiple hold PASSED");
                    stage=-1;
                    mc.stop();
                }
            }
            case 51 -> {
                int key = org.lwjgl.glfw.GLFW.GLFW_KEY_F;
                if (ticks == 10) {
                    mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_PRESS, 0);
                }
                if (ticks == 14) {
                    if (ClientParcels.active(mc.player) || !storedSizes().equals(List.of(1425, 1750))) {
                        throw new IllegalStateException("Batch pickup fired before half a second");
                    }
                    screenshot(mc, "backpack-pickup-hold-progress.png");
                }
                if (ticks == 26) {
                    if (!ClientParcels.active(mc.player)) throw new IllegalStateException("Hold did not start batch pickup");
                    mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_RELEASE, 0);
                }
                if (ticks == 64) {
                    var stored = BackpackStorage.load(MealNetwork.clientBackpack.save(mc.level.registryAccess()), mc.level.registryAccess());
                    var items = new java.util.ArrayList<BackpackStorage.Entry>();
                    stored.entries().forEach(items::add);
                    if (items.size() != 4 || items.stream().anyMatch(entry -> entry.count() != 1)
                            || items.stream().noneMatch(entry -> entry.stack().is(Xbgd.TONGS.get()))
                            || items.stream().noneMatch(entry -> entry.stack().is(Xbgd.SPECIMEN.get())
                                    && entry.stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)
                                            .copyTag().getInt("size") == 1560)) {
                        throw new IllegalStateException("Batch items or specimen size missing from the dedicated backpack");
                    }
                    if (mc.player.getInventory().items.stream().anyMatch(GroundParcel::belongs)
                            || !state.count(soup).equals(BigInteger.valueOf(133))) {
                        throw new IllegalStateException("Batch pickup routed items to the wrong storage");
                    }
                    var survivors = mc.level.getEntitiesOfClass(GroundParcel.class,mc.player.getBoundingBox().inflate(3));
                    if (survivors.size()!=1 || GroundParcel.nearest(mc.player)!=null || GroundParcel.canBatchPickUp(mc.player)) {
                        throw new IllegalStateException("Outside parcel should remain without a pickup hint");
                    }
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_E);
                }
                if (ticks == 75) {
                    if (!(mc.screen instanceof BackpackScreen bag)) throw new IllegalStateException("Backpack did not open");
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 5, 0);
                }
                if (ticks == 81) {
                    screenshot(mc, "backpack-other.png");
                }
                if (ticks == 89) {
                    var bag = (BackpackScreen) mc.screen;
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2, 0);
                }
                if (ticks == 97) {
                    screenshot(mc, "backpack-pickup-stored.png");
                    var bag = (BackpackScreen) mc.screen;
                    bag.onClose();
                }
                if (ticks == 107) {
                    if (mc.screen != null || ToolWheel.Tool.TONGS.find(mc.player) >= -1) {
                        throw new IllegalStateException("Picked-up tongs are missing from the tool wheel");
                    }
                    wheelTongs = wheelIndex(ToolWheel.Tool.TONGS);
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_TAB);
                    if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Tab did not open the tool wheel");
                    wheelCursor(mc, wheel, wheelTongs);
                }
                if (ticks == 117) {
                    screenshot(mc, "tool-wheel-tongs.png");
                    var wheel = (ToolWheelScreen) mc.screen;
                    int x = wheel.slotX(wheelTongs);
                    int y = wheel.slotY(wheelTongs);
                    wheel.mouseClicked(x, y, 0);
                    wheel.mouseReleased(x, y, 0);
                }
                if (ticks == 134) {
                    if (mc.screen != null || !ClientTongs.equipped(mc.player)
                            || mc.player.getInventory().items.stream().anyMatch(GroundParcel::belongs)) {
                        throw new IllegalStateException("Wheel tool did not equip independently of the vanilla inventory");
                    }
                    LogUtils.getLogger().info("XBGD backpack smoke passed: tap pickup, half-second hold, 1.5-block radius, item migration, and wheel equip");
                    stage = -1;
                }
            }
            default -> throw new IllegalStateException("Unknown stage");
        }
    }

    private static List<Integer> storedSizes() {
        var sizes = new java.util.ArrayList<Integer>();
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (entry.stack().is(Xbgd.SPECIMEN.get())) {
                sizes.add(entry.stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getInt("size"));
            }
        }
        sizes.sort(Integer::compare);
        return sizes;
    }

    private static int specimenSlot() {
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (entry.stack().is(Xbgd.SPECIMEN.get())) return entry.slot();
        }
        throw new IllegalStateException("Missing backpack specimen");
    }

    private static int wheelIndex(ToolWheel.Tool tool) {
        return java.util.Arrays.asList(ToolWheel.order()).indexOf(tool);
    }

    private static void wheelKey(Minecraft mc, int action) {
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), org.lwjgl.glfw.GLFW.GLFW_KEY_TAB, 0, action, 0);
    }

    private static void keyboard(Minecraft mc, int key) {
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_PRESS, 0);
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_RELEASE, 0);
    }

    private static void wheelCursor(Minecraft mc, ToolWheelScreen wheel, int slot) {
        wheel.mouseMoved(wheel.slotX(slot), wheel.slotY(slot));
    }

    private static double wheelX(ToolWheelScreen wheel, int slot, double distance) {
        double center = wheel.width / 2.0;
        return center + (wheel.slotX(slot) - center) * distance;
    }

    private static double wheelY(ToolWheelScreen wheel, int slot, double distance) {
        double center = wheel.height / 2.0;
        return center + (wheel.slotY(slot) - center) * distance;
    }

    private static void checkItemViews(Minecraft mc) {
        for (var item : List.of(Xbgd.TONGS.get(), Xbgd.SPECIMEN.get(), Xbgd.SOUP.get())) {
            var original = mc.getItemRenderer().getModel(new ItemStack(item), mc.level, mc.player, 0);
            var gui = original.applyTransform(ItemDisplayContext.GUI, new com.mojang.blaze3d.vertex.PoseStack(), false);
            for (var context : List.of(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)) {
                var hand = original.applyTransform(context, new com.mojang.blaze3d.vertex.PoseStack(), false);
                if (gui == hand || gui == mc.getModelManager().getMissingModel() || hand == mc.getModelManager().getMissingModel()) {
                    throw new IllegalStateException("Missing or unsplit item models for " + item);
                }
            }
        }
    }

    private static void checkPocketMotion() {
        var motion = new TongsMotion(100, 104, ShoreCrab.REFERENCE_SIZE, false);
        var variantMotion = new TongsMotion(100, 104, ShoreCrab.REFERENCE_SIZE, true);
        for (var skin : net.minecraft.client.resources.PlayerSkin.Model.values()) {
            for (boolean firstPerson : new boolean[]{true, false}) {
                var clamped = TongsClips.sample(skin, firstPerson, motion, 108).catchPose();
                var inHand = TongsClips.sample(skin, firstPerson, motion, 133).catchPose();
                var carrying = TongsClips.sample(skin, firstPerson, motion, 134.5).catchPose();
                var atPocket = TongsClips.sample(skin, firstPerson, motion, 136.5).catchPose();
                var tucked = TongsClips.sample(skin, firstPerson, motion, 139).catchPose();
                var variant = TongsClips.sample(skin, firstPerson, variantMotion, 111).catchPose();
                if (clamped.variant() || !variant.variant() || variant.scale() != 1 || variant.ticks() != 3) {
                    throw new IllegalStateException("Incorrect variant specimen animation: " + variant);
                }
                if (clamped.scale() != 1 || clamped.toHand() != 0 || clamped.pocketPose() != 0
                        || inHand.scale() != 1 || inHand.toHand() != 1
                        || carrying.scale() != 1 || carrying.toHand() != 1 || carrying.pocketPose() <= 0
                        || atPocket.toHand() != 1 || atPocket.pocketPose() < 0.99
                        || atPocket.scale() <= 0 || atPocket.scale() >= 1 || tucked.scale() != 0) {
                    throw new IllegalStateException("Incorrect specimen transfer: " + List.of(clamped, inHand, atPocket, tucked));
                }
            }
        }
    }

    private static ShoreCrab nearbyCrab(Minecraft mc) {
        return mc.level.getEntitiesOfClass(ShoreCrab.class, new AABB(mc.player.blockPosition()).inflate(8),
                ShoreCrab::isAlive).stream().findFirst().orElse(null);
    }

    private static void openCreativeTab(CreativeModeInventoryScreen screen) {
        var tab = Xbgd.CREATIVE_TAB.get();
        var tabs = CreativeModeTabRegistry.getSortedCreativeModeTabs().stream()
                .filter(net.minecraft.world.item.CreativeModeTab::hasAnyItems).toList();
        int index = tabs.indexOf(tab);
        if (index < 0) throw new IllegalStateException("Missing creative tab");
        int first = index / 10 * 10;
        var page = new CreativeTabsScreenPage(tabs.subList(first, Math.min(first + 10, tabs.size())));
        var pageButtons = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast).toList();
        if (!pageButtons.isEmpty()) {
            var previous = pageButtons.stream().filter(button -> button.getMessage().getString().equals("<")).findFirst().orElseThrow();
            var next = pageButtons.stream().filter(button -> button.getMessage().getString().equals(">")).findFirst().orElseThrow();
            for (int i = 10; i < tabs.size(); i += 10) previous.onPress();
            for (int i = 0; i < first; i += 10) next.onPress();
        }
        int column = page.getColumn(tab);
        int x = tab.isAlignedRight() ? screen.getXSize() - 27 * (7 - column) + 1 : 27 * column;
        int y = page.isTop(tab) ? -32 : screen.getYSize();
        screen.mouseReleased(screen.getGuiLeft() + x + 13, screen.getGuiTop() + y + 16, 0);
        if (xbgd.mixin.CreativeTabAccess.xbgd$selectedTab() != tab) {
            throw new IllegalStateException("Creative tab did not open");
        }
    }

    private static void checkCreativeTab(Minecraft mc) {
        CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(), true, mc.level.registryAccess());
        var tab = Xbgd.CREATIVE_TAB.get();
        for (var entry : Xbgd.ITEMS.getEntries()) {
            ItemStack stack = new ItemStack(entry.get());
            if (tab.getDisplayItems().stream().noneMatch(displayed -> ItemStack.isSameItem(displayed, stack))
                    || !CreativeModeTabs.searchTab().contains(stack)) {
                throw new IllegalStateException("Item missing from creative inventory: " + entry.getId());
            }
        }
    }

    private static void checkStorageGrid() {
        int top = 30;
        for (int panelWidth : new int[]{105, 146, 188}) {
            for (int screenHeight : new int[]{150, 201, 360, 471}) {
                int viewport = screenHeight-53;
                double row = viewport/9.0;
                double limit = 16*row;
                var scroll = new MealScroll();
                scroll.advance(1000, limit);
                scroll.begin(1000);
                scroll.drag(25*row, 1016);
                scroll.end(1016);
                for (long time = 1032; time <= 2400; time += 16) scroll.advance(time, limit);
                double center = top+24.5*row-scroll.position();
                int radius = (int)Math.min((panelWidth-34)/4,row)/2-2;
                if (scroll.position() != limit || center-radius-2 < top
                        || center+radius+1 > top+viewport) {
                    throw new IllegalStateException("Last item or its decorations are clipped after scrolling to the end");
                }
            }
        }
    }

    private static void command(Minecraft mc, String command) {
        mc.player.connection.sendCommand(command);
    }

    private static void selectTool(ToolWheel.Tool tool) {
        if (!ToolWheel.equip(tool)) throw new IllegalStateException("Tool wheel could not select " + tool);
    }

    private static void netInput(KeyMapping key, int button) {
        var input = new net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered(
                button, key, net.minecraft.world.InteractionHand.MAIN_HAND);
        if (!net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(input).isCanceled())
            throw new IllegalStateException("Net input leaked to vanilla");
    }

    private static void mealKey(boolean down) {
        ClientMeals.MEAL_KEY.setDown(down);
        if (down) KeyMapping.click(InputConstants.getKey(ClientMeals.MEAL_KEY.saveString()));
    }

    private static void tap(BackpackScreen screen, int x, int y) {
        screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
    }

    private static Object pouchField(BackpackScreen screen, String name) {
        try {
            var field = BackpackScreen.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(screen);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void checkScrollPhysics() {
        var scroll = new MealScroll();
        scroll.advance(1000, 160);
        scroll.begin(1000);
        scroll.drag(-45, 1016);
        if (scroll.position() >= 0 || scroll.position() <= -45) throw new IllegalStateException("Missing edge resistance");
        scroll.end(1016);
        for (long time = 1032; time <= 2200; time += 16) scroll.advance(time, 160);
        if (Math.abs(scroll.position()) > 2) throw new IllegalStateException("List did not settle after overscroll");
        scroll.reset();
        scroll.advance(2200, 160);
        scroll.wheel(30);
        scroll.advance(2216, 160);
        if (scroll.position() <= 0 || scroll.position() >= 25) throw new IllegalStateException("Wheel did not ease into motion");
        scroll.begin(2216);
        scroll.drag(100, 2232);
        double atRelease = scroll.position();
        scroll.end(2232);
        scroll.advance(2248, 160);
        if (scroll.position() <= atRelease) throw new IllegalStateException("Missing release momentum");
        for (long time = 2264; time <= 3400; time += 16) scroll.advance(time, 160);
        if (scroll.position() < 0 || scroll.position() > 160.25) throw new IllegalStateException("List exceeded its resting bounds");
    }

    private static void attackKey(Minecraft mc, boolean down) {
        var attack = mc.options.keyAttack;
        attack.setDown(down);
        if (down) KeyMapping.click(InputConstants.getKey(attack.saveString()));
    }

    private static int mangoSlot(BackpackStorage bag) {
        for (var entry : bag.entries()) if (entry.stack().is(Xbgd.MANGO.get())) return entry.slot();
        throw new IllegalStateException("Mango missing from test backpack");
    }

    private static int marketExpected;
    private static void checkTreeSidebar(Minecraft mc) {
        if (ticks == 20) mc.setScreen(new BackpackScreen());
        if (mc.screen instanceof BackpackScreen bag) {
            int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
            int categoryY = bag.height / 2 - gap * 5 / 2 + gap;
            int left = bag.width - bag.panelWidth();
            int width = Math.min(138, Math.max(70, left - 12));
            int top = Math.max(28, (bag.height - 197) / 2);
            if (ticks == 32) clickTreeSidebar(bag, bag.width - 15, categoryY);
            if (ticks == 39) clickTreeSidebar(bag, left + 6 + (bag.panelWidth() - 34) / 8,
                    28 + (bag.height - 53) / 18);
            if (ticks == 53) screenshot(mc, "welcoming-pine-sidebar.png");
            if (ticks == 61) clickTreeSidebar(bag, left - width / 2 + 15, top + 141);
        }
        if (ticks == 70) {
            if (!"zh_cn".equals(mc.getLanguageManager().getSelected()) || !ClientPlacement.active()) {
                throw new IllegalStateException("Chinese tree sidebar did not start planting");
            }
            mc.player.setXRot(60);
            mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Rot(
                    mc.player.getYRot(), 60, mc.player.onGround()));
        }
        if (ticks == 78) {
            var target = ClientPlacement.target();
            if (!target.valid()) throw new IllegalStateException("Tree placement target is invalid: " + target);
            releasePosition = target.point();
            ClientPlacement.key(70, 1);
        }
        if (ticks == 90) {
            var pine = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id("plant_101"));
            boolean placed = mc.level.getEntitiesOfClass(GroundParcel.class, new AABB(releasePosition, releasePosition).inflate(.5))
                    .stream().anyMatch(parcel -> parcel.decoration() && parcel.display().is(pine));
            if (!placed || ClientPlacement.active()) throw new IllegalStateException("Tree was not planted");
            screenshot(mc, "welcoming-pine-planted.png");
            LogUtils.getLogger().info("XBGD tree sidebar smoke passed (zh_cn): planting button and confirmed placement");
            stage = -1;
            mc.stop();
        }
    }

    private static void clickTreeSidebar(BackpackScreen bag, int x, int y) {
        bag.mouseClicked(x, y, 0);
        bag.mouseReleased(x, y, 0);
    }

    private static void checkLandCreature(Minecraft mc) {
        var species = ShoreSpecies.byId("bug_wandering_glider");
        if (ticks == 10) {
            var tested = mc.getSingleplayerServer();
            var playerId = mc.player.getUUID();
            tested.execute(() -> {
                var player = tested.getPlayerList().getPlayer(playerId);
                var level = player.serverLevel();
                var origin = player.blockPosition();
                var flower = origin.offset(5, 0, 0);
                if (!LandHabitat.allows(level, origin, "grass", "all", "day", null)
                        || LandHabitat.allows(level, origin, "grass", "all", "night", null)
                        || LandHabitat.allows(level, origin, "grass", "all", "all", "rain")
                        || LandHabitat.allows(level, flower, "flowers", "all", "all", null))
                    throw new IllegalStateException("Terrestrial spawn conditions rejected the grass/day fixture");
                level.setBlockAndUpdate(flower.east(), net.minecraft.world.level.block.Blocks.DANDELION.defaultBlockState());
                if (!LandHabitat.allows(level, flower, "flowers", "all", "all", null))
                    throw new IllegalStateException("Flower habitat rejected a dandelion");
                if (LandHabitat.allows(level, origin, "river", "all", "all", null))
                    throw new IllegalStateException("River habitat accepted a dry site");
                var river = net.minecraft.world.level.biome.Biomes.RIVER.location();
                tested.getCommands().performPrefixedCommand(player.createCommandSourceStack().withSuppressedOutput(),
                        "fillbiome ~-5 ~-5 ~-5 ~5 ~5 ~5 " + river);
                level.setBlockAndUpdate(origin.east(3).below(), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
                if (!LandHabitat.allows(level, origin, "river", "all", "all", null))
                    throw new IllegalStateException("River habitat rejected a tagged water site");
                var hatch = origin.south(2).below();
                var egg = species.egg.toStack();
                var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(hatch).add(0, .5, 0),
                        net.minecraft.core.Direction.UP, hatch, false);
                egg.useOn(new net.minecraft.world.item.context.UseOnContext(level, player,
                        net.minecraft.world.InteractionHand.MAIN_HAND, egg, hit) {});
                var bug = level.getEntitiesOfClass(ShoreCrab.class, new AABB(hatch).inflate(2),
                        entity -> entity.species() == species).stream().findFirst().orElseThrow();
                bug.moveTo(player.getX(), player.getY() + .9, player.getZ() + 2.2, 20, 0);
                var tag = new net.minecraft.nbt.CompoundTag();
                tag.putInt("size", 530);
                bug.readAdditionalSaveData(tag);
                bug.setNoAi(true);
                var meals = Xbgd.state(player);
                Xbgd.store(player, meals, List.of(bug.specimen().copyWithCount(99 * 10 + 17)));
                Xbgd.commit(player, meals);
            });
        }
        if (ticks == 27) {
            if (!"zh_cn".equals(mc.getLanguageManager().getSelected())
                    || mc.level.getEntitiesOfClass(ShoreCrab.class, mc.player.getBoundingBox().inflate(4),
                    bug -> bug.species() == species && bug.sizeCm100() == 530).size() != 1)
                throw new IllegalStateException("Chinese terrestrial entity fixture did not load");
            screenshot(mc, "land-dragonfly-model.png");
            mc.setScreen(new BackpackScreen());
        }
        if (mc.screen instanceof BackpackScreen bag) {
            int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
            int left = bag.width - bag.panelWidth();
            if (ticks == 41) clickTreeSidebar(bag, bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2);
            if (ticks == 43) screenshot(mc, "backpack-first-grid.png");
            if (ticks == 48) clickTreeSidebar(bag, left + 6 + (bag.panelWidth() - 34) / 8,
                    28 + 5 * (bag.height - 53) / 18);
            if (ticks == 62) screenshot(mc, "land-dragonfly-sidebar.png");
            if (ticks == 68) {
                int w = Math.min(138, Math.max(70, left - 12));
                int y = Math.max(28, (bag.height - 167) / 2);
                clickTreeSidebar(bag, left - w / 2, y + 151);
            }
        }
        if (ticks == 85) {
            if (!ClientShowcase.visible(mc.player)) throw new IllegalStateException("Land creature showcase did not open");
            LogUtils.getLogger().info("XBGD land smoke passed: grass, flowers, river, day/night and rain gates, entity and showcase");
            stage = -1;
            mc.stop();
        }
    }

    private static void assertDecorationAt(Minecraft mc, Vec3 position) {
        var box = new AABB(position, position).inflate(.2);
        if (mc.level.getEntitiesOfClass(GroundParcel.class, box).stream()
                .noneMatch(parcel -> parcel.decoration() && parcel.position().distanceToSqr(position) < .0001))
            throw new IllegalStateException("Decoration did not settle at " + position);
    }

    private static void pinSeaCatch(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var playerId = mc.player.getUUID();
        server.execute(() -> {
            try {
                var casts = Fishing.class.getDeclaredField("casts");
                casts.setAccessible(true);
                var cast = ((java.util.Map<?, ?>) casts.get(null)).get(server.getPlayerList().getPlayer(playerId));
                var species = cast.getClass().getDeclaredField("species");
                var profile = cast.getClass().getDeclaredField("struggle");
                species.setAccessible(true);
                profile.setAccessible(true);
                species.set(cast, AquaticCatalog.byId("fish_hei_wei"));
                profile.set(cast, FishingStruggle.Profile.STUBBORN);
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Could not pin smoke-test catch", ex);
            }
        });
    }

    private static void checkAquatic(Minecraft mc) {
        var red = AquaticCatalog.byId("fish_red_moon_snakehead").stack();
        var koi = AquaticCatalog.byId("fish_tricolor_koi").stack();
        var crab = new ItemStack(Xbgd.SPECIMEN.get());
        var shore = ShoreSpecies.byId("shore_hermit_crab");
        var shoreItem = new ItemStack(shore.item.get());
        if (ticks == 20) {
            var egg = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                    Xbgd.id("fish_tricolor_koi_spawn_egg")));
            if (!(egg.getItem() instanceof net.minecraft.world.item.SpawnEggItem spawnEgg)
                    || AquaticSpawns.fixed(spawnEgg.getType(egg)) != AquaticCatalog.of(koi)
                    || !egg.getHoverName().getString().equals("\u751f\u6210\u4e09\u8272\u9526\u9ca4"))
                throw new IllegalStateException("Aquatic spawn egg did not resolve its species and localized name");
            var body = mc.getItemRenderer().getModel(koi, mc.level, null, 0)
                    .applyTransform(ItemDisplayContext.NONE, new com.mojang.blaze3d.vertex.PoseStack(), false);
            var bodyFaces = body.getQuads(null, null, net.minecraft.util.RandomSource.create(0));
            if (bodyFaces.isEmpty() || bodyFaces.stream().anyMatch(face -> face.getSprite().contents().width() != 64))
                throw new IllegalStateException("Aquatic display did not load the 64x64 Bedrock skin");
            checkAquaticSpawnRules();
            checkAquaticSurfaceWorld(mc, spawnEgg.getType(egg));
            if (!"zh_cn".equals(mc.getLanguageManager().getSelected())
                    || !red.getHoverName().getString().equals("红月雷龙")
                    || !koi.getHoverName().getString().equals("三色锦鲤")
                    || BackpackScreen.quality(red) != 4 || BackpackScreen.quality(koi) != 3
                    || !ItemInfo.of(koi).source().equals("钓鱼\n河域钓取"))
                throw new IllegalStateException("Aquatic localization or quality is incorrect");
            if (ItemInfo.of(shoreItem).description().isBlank() || shore.details().isEmpty()
                    || shore.details().stream().anyMatch(detail -> detail.value().startsWith("detail.xbgd."))
                    || FishObservations.rows(koi).isEmpty())
                throw new IllegalStateException("Missing localized creature details");
            for (var item : List.of(red, koi, shoreItem, egg)) {
                var model = mc.getItemRenderer().getModel(item, mc.level, null, 0);
                var gui = model.applyTransform(ItemDisplayContext.GUI, new com.mojang.blaze3d.vertex.PoseStack(), false);
                var faces = gui.getQuads(null, null, net.minecraft.util.RandomSource.create(0));
                if (model == mc.getModelManager().getMissingModel() || faces.isEmpty() || gui.usesBlockLight()
                        || faces.stream().anyMatch(face -> face.getSprite().contents().width() != 32
                                || face.getSprite().contents().height() != 32))
                    throw new IllegalStateException("Missing front-lit 32x32 creature icon: " + item);
            }
            mc.setScreen(new BackpackScreen());
        }
        if (mc.screen instanceof BackpackScreen bag) {
            int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
            int left = bag.width - bag.panelWidth();
            int width = Math.min(138, Math.max(70, left - 12));
            int top = Math.max(28, (bag.height - 167) / 2);
            int row = 28 + (bag.height - 53) / 18;
            int step = (bag.panelWidth() - 34) / 4;
            if (ticks == 32) clickTreeSidebar(bag, bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2);
            if (ticks == 39) clickTreeSidebar(bag, left + 6 + step / 2, row);
            if (ticks == 52) screenshot(mc, "aquatic-undonated.png");
            if (ticks == 59) clickTreeSidebar(bag, left + 6 + step / 2 + step * 2, row);
            if (ticks == 67) clickTreeSidebar(bag, left - width / 2 + 3, top + 109);
            if (ticks == 81) screenshot(mc, "aquatic-koi-details.png");
            if (ticks == 86) mc.setScreen(null);
        }
        if (ticks == 90) {
            command(mc, "petitplanet_museum donate @s xbgd:fish_red_moon_snakehead");
            command(mc, "petitplanet_museum donate @s xbgd:fish_red_moon_snakehead");
            command(mc, "petitplanet_museum donate @s xbgd:shore_crab_specimen");
        }
        if (ticks == 105) {
            if (!MealNetwork.clientDonated.equals(java.util.Set.of(Museum.species(red), Museum.species(crab)))
                    || storedCount(red) != 2 || storedCount(koi) != 1 || storedCount(crab) != 0)
                throw new IllegalStateException("Donation did not move exactly one specimen or update species status");
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            var probe = new java.util.concurrent.CompletableFuture<Boolean>();
            server.execute(() -> {
                try {
                    var player = server.getPlayerList().getPlayer(id);
                    var other = new net.minecraft.server.level.ServerPlayer(server, player.serverLevel(),
                            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "MuseumIsolation"),
                            net.minecraft.server.level.ClientInformation.createDefault());
                    var entries = Museum.collection(player, Museum.Habitat.AQUATIC).entries().iterator();
                    var stored = entries.next().stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                    boolean restricted = !server.getCommands().getDispatcher().getRoot().getChild("petitplanet_museum")
                            .canUse(player.createCommandSourceStack().withPermission(0));
                    probe.complete(!entries.hasNext() && stored != null && stored.copyTag().getInt("size") == 3030
                            && Museum.donated(other).isEmpty() && restricted);
                } catch (Exception error) { probe.completeExceptionally(error); }
            });
            if (!probe.orTimeout(3, java.util.concurrent.TimeUnit.SECONDS).join())
                throw new IllegalStateException("Museum lost specimen data, player isolation or command permission");
            command(mc, "petitplanet_museum clear backpack @s aquatic");
        }
        if (ticks == 115) {
            if (storedCount(red) != 0 || storedCount(koi) != 0 || !MealNetwork.clientDonated.contains(Museum.species(red)))
                throw new IllegalStateException("Backpack clear also affected the museum");
            command(mc, "petitplanet_museum clear museum @s aquatic");
        }
        if (ticks == 126) {
            if (!MealNetwork.clientDonated.equals(java.util.Set.of(Museum.species(crab))))
                throw new IllegalStateException("Clearing the aquatic museum changed an unrelated habitat");
            LogUtils.getLogger().info("XBGD aquatic smoke passed (zh_cn): models, spawn egg, habitat rules, surface spawn, donation and isolation");
            stage=-1;mc.stop();
        }
    }

    private static void checkAquaticSpawnRules() {
        var fair = net.minecraft.world.level.biome.Biome.Precipitation.NONE;
        var rain = net.minecraft.world.level.biome.Biome.Precipitation.RAIN;
        var snow = net.minecraft.world.level.biome.Biome.Precipitation.SNOW;
        int checked = 0;
        for (var fish : AquaticCatalog.all()) {
            var data = FishObservations.of(fish.id());
            if (data == null) continue;
            boolean hexia = !data.region().startsWith("taffeh");
            var precipitation = "snow".equals(data.weather()) || "snow_season_islet".equals(data.region()) ? snow
                    : "rain".equals(data.weather()) ? rain : fair;
            long time = "night".equals(data.time()) ? 18_000 : 5_000;
            if (!new FishHabitat.Water(fish.sea(), data.habitat(), hexia, true, time, precipitation, true).permits(fish)
                    || new FishHabitat.Water(!fish.sea(), data.habitat(), hexia, true, time, precipitation, true).permits(fish)
                    || new FishHabitat.Water(fish.sea(), "other", hexia, true, time, precipitation, true).permits(fish)
                    || (!"all".equals(data.time()) &&
                        new FishHabitat.Water(fish.sea(), data.habitat(), hexia, true, time + 12_000, precipitation, true).permits(fish))
                    || (data.weather() != null &&
                        new FishHabitat.Water(fish.sea(), data.habitat(), hexia, true, time, precipitation, false).permits(fish))
                    || (data.region().contains("islet") &&
                        new FishHabitat.Water(fish.sea(), data.habitat(), hexia, false, time, precipitation, true).permits(fish)))
                throw new IllegalStateException("Incorrect habitat, time, weather or island constraint for " + fish.id());
            checked++;
        }
        if (checked != 111) throw new IllegalStateException("Aquatic observations missing: " + checked);
    }

    private static void checkAquaticSurfaceWorld(Minecraft mc, net.minecraft.world.entity.EntityType<?> eggType) {
        var server = mc.getSingleplayerServer();
        var playerId = mc.player.getUUID();
        var probe = new java.util.concurrent.CompletableFuture<Void>();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayer(playerId);
                var world = player.serverLevel();
                var pond = player.blockPosition().offset(4, 66, 4);
                var type = Xbgd.MEDIUM_FISH.get();
                var reason = net.minecraft.world.entity.MobSpawnType.NATURAL;
                var water = net.minecraft.world.level.block.Blocks.WATER.defaultBlockState();
                var original = new java.util.LinkedHashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
                try {
                    for (var pos : List.of(pond, pond.north(), pond.west())) {
                        original.put(pos, world.getBlockState(pos));
                        world.setBlock(pos, water, 2);
                    }
                    if (!net.minecraft.world.entity.SpawnPlacements.checkSpawnRules(type, world, reason, pond, world.random))
                        throw new IllegalStateException("Aquatic natural spawn rejected a valid open surface");
                    var fish = type.create(world);
                    fish.setPos(pond.getX() + .5, pond.getY(), pond.getZ() + .5);
                    fish.finalizeSpawn(world, world.getCurrentDifficultyAt(pond), reason, null);
                    var save = new net.minecraft.nbt.CompoundTag();
                    fish.addAdditionalSaveData(save);
                    var species = AquaticCatalog.byId(save.getString("xbgd_aquatic_species"));
                    var reloaded = type.create(world);
                    reloaded.readAdditionalSaveData(save);
                    if (species == null || !FishHabitat.at(world, pond).permits(species) || reloaded.catchSpecies(pond) != species)
                        throw new IllegalStateException("Natural fish did not retain the selected species");
                    var spawned = eggType.spawn(world, pond, net.minecraft.world.entity.MobSpawnType.SPAWN_EGG);
                    try {
                        if (!(spawned instanceof SurfaceFish fixed)
                                || fixed.catchSpecies(pond) != AquaticCatalog.byId("fish_tricolor_koi"))
                            throw new IllegalStateException("Spawn egg used an ambient pool instead of its own species");
                    } finally {
                        if (spawned != null) spawned.discard();
                    }
                    var roof = pond.above();
                    original.put(roof, world.getBlockState(roof));
                    world.setBlock(roof, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
                    if (net.minecraft.world.entity.SpawnPlacements.checkSpawnRules(type, world, reason, pond, world.random))
                        throw new IllegalStateException("Aquatic natural spawn accepted covered water");
                } finally {
                    original.forEach((pos, state) -> world.setBlock(pos, state, 2));
                }
                probe.complete(null);
            } catch (Exception error) {
                probe.completeExceptionally(error);
            }
        });
        probe.orTimeout(5, java.util.concurrent.TimeUnit.SECONDS).join();
    }

    private static long storedCount(ItemStack stack) {
        long count = 0;
        for (var entry : MealNetwork.clientBackpack.entries()) if (entry.stack().is(stack.getItem())) count += entry.count();
        return count;
    }

    private static void checkFoodDetailsLanguage(Minecraft mc) {
        var tea = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(Xbgd.id("dish_recipe_122"));
        var stack = new ItemStack(tea);
        var details = java.util.Objects.requireNonNull(FoodDetails.of(stack));
        boolean ingredients = details.rows().stream().anyMatch(row ->
                "食材".equals(net.minecraft.network.chat.Component.translatable(row.label()).getString())
                        && row.value().contains("紫色鲜花"));
        if (!"zh_cn".equals(mc.getLanguageManager().getSelected())
                || !"甜瓜珍色花茶".equals(stack.getHoverName().getString())
                || !"饮品".equals(details.kind()) || !ingredients
                || !ItemInfo.of(stack).description().contains("香瓜")) {
            throw new IllegalStateException("Expected Chinese food details and name");
        }
    }

    private static void checkFoodDetails(BackpackScreen bag, boolean expanded) {
        try {
            var state = BackpackScreen.class.getDeclaredField("infoExpanded");
            state.setAccessible(true);
            if (state.getBoolean(bag) != expanded) throw new IllegalStateException("Unexpected food detail expansion state");
            var offset = BackpackScreen.class.getDeclaredField("infoOffset");
            offset.setAccessible(true);
            bag.mouseScrolled(bag.width / 2.0, bag.height / 2.0, 0, -30);
            if ((offset.getInt(bag) > 0) != expanded) throw new IllegalStateException("Unexpected food detail scroll");
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void clickFoodDetailsToggle(BackpackScreen bag) {
        try {
            var field = BackpackScreen.class.getDeclaredField("infoToggle");
            field.setAccessible(true);
            var hit = java.util.Objects.requireNonNull(field.get(bag), "Missing food detail icon");
            var x = hit.getClass().getDeclaredMethod("x");
            var y = hit.getClass().getDeclaredMethod("y");
            x.setAccessible(true);
            y.setAccessible(true);
            int px = (int)x.invoke(hit) + 4;
            int py = (int)y.invoke(hit) + 4;
            bag.mouseClicked(px, py, 0);
            bag.mouseReleased(px, py, 0);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }

    private static void clickFishing() {
        for (int action : new int[]{org.lwjgl.glfw.GLFW.GLFW_PRESS, org.lwjgl.glfw.GLFW.GLFW_RELEASE}) {
            var event = new net.neoforged.neoforge.client.event.InputEvent.MouseButton.Pre(
                    org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT, action, 0);
            if (!net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event).isCanceled())
                throw new IllegalStateException("Fishing click leaked through to the vanilla attack");
        }
    }

    private static void checkAim(Minecraft mc, FishingAimRender.Target expected, String file) {
        var hit = ClientFishing.aim();
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK || ClientFishing.aimTarget(hit) != expected)
            throw new IllegalStateException("Expected " + expected + " aim, got " + ClientFishing.aimTarget(hit)
                    + " at " + hit.getLocation());
        screenshot(mc, file);
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int[] quadrants = new int[4];
            int cx=image.getWidth()/2, cy=image.getHeight()/2;
            int halfWidth=image.getWidth()/32, halfHeight=image.getHeight()/24;
            for (int y = cy-halfHeight; y < cy+halfHeight; y++) {
                for (int x = cx-halfWidth; x < cx+halfWidth; x++) {
                    int rgb = image.getPixelRGBA(x, y);
                    int r = rgb & 255, g = rgb >> 8 & 255, b = rgb >> 16 & 255;
                    if (expected == FishingAimRender.Target.BLOCK ? r > 160 && r > g+38 && r > b+22
                            : g > 180 && b > 180 && g > r+14 && b > r+14)
                        quadrants[(x<cx?0:1)+(y<cy?0:2)]++;
                }
            }
            for(int ink:quadrants)if (ink < 6)
                throw new IllegalStateException("Aim stencil is not visible in " + file + ": " + java.util.Arrays.toString(quadrants));
        }
    }

    private static void checkParcelModels(Minecraft mc, boolean detailed) {
        var manager = mc.getModelManager();
        for (var box : ClientParcels.Box.values()) {
            var id = box.model();
            var model = manager.getModel(id);
            var path = id.id().getPath();
            var faces = model.getQuads(null, null, net.minecraft.util.RandomSource.create(0));
            if (path.endsWith("_v2") != detailed || model == manager.getMissingModel() || faces.isEmpty()
                    || faces.stream().anyMatch(face -> !face.getSprite().contents().name().equals(Xbgd.id(path)))) {
                throw new IllegalStateException("Missing parcel model or atlas: " + id);
            }
        }
    }

    private static void checkCatchSky(Minecraft mc) {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            // This fixture has a clear sky above the embrace. The ghost used to cut into the top center.
            int darkPixels = 0;
            for (int y = 0; y < image.getHeight() / 24; y++) {
                for (int x = image.getWidth() * 2 / 5; x < image.getWidth() * 3 / 5; x++) {
                    int rgb = image.getPixelRGBA(x, y);
                    if ((rgb & 255) + (rgb >> 8 & 255) + (rgb >> 16 & 255) < 170) darkPixels++;
                }
            }
            if (darkPixels > 12) throw new IllegalStateException("Unexpected geometry above the caught fish: " + darkPixels);
        }
    }

    private static Button settingsButton(Minecraft mc,String name) {
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button->button.getMessage().getString().equals(name)).findFirst().orElseThrow();
    }

    private static void putTestSoup(Minecraft mc,double offset) {
        command(mc,"summon xbgd:ground_parcel ~"+offset+" ~ ~ {Decoration:1b,VisualSurface:1b,Items:[{id:\"xbgd:mushroom_soup\",count:1}]}");
    }

    private static void advance() {
        LogUtils.getLogger().info("XBGD meal smoke completed stage {}", stage);
        stage++;
        ticks = 0;
    }

    private static void checkStrengthHudMotion() {
        var motion = new StrengthHudMotion();
        long now = 1000;
        motion.sync(0, 30, now);
        motion.sync(0, 60, now + 20);
        if (motion.visible(now + 50)) throw new IllegalStateException("Strength HUD woke without a strength change");
        motion.exhausted(now += 100);
        motion.frame(now);
        motion.frame(now + 170);
        if (motion.scale(now + 170) <= 1 || !motion.low() || motion.warningScale(now + 170) == 1) {
            throw new IllegalStateException("Exhaustion overshoot or low-strength pulse is missing");
        }
        long idle = now + StrengthHudMotion.IDLE_MS;
        if (motion.opacity(idle) != 1 || motion.opacity(idle + 150) >= 1 || motion.scale(idle + 240) != 0) {
            throw new IllegalStateException("Strength HUD did not fade and shrink after 3 seconds");
        }
        float shrinking = motion.scale(idle + 170);
        motion.sync(1, 60, idle + 170);
        if (motion.scale(idle + 170) != shrinking || motion.scale(idle + 460) != 1) {
            throw new IllegalStateException("A strength gain did not reverse the in-progress shrink");
        }
        now = idle + 480;
        motion.sync(30, 30, now);
        for (int expected = 1; expected <= 30; expected++) {
            now += 35;
            motion.frame(now);
            motion.frame(now);
            if (motion.displayed() != expected || motion.numberScale(now) <= 1 || motion.low() != (expected < 5)) {
                throw new IllegalStateException("The counter skipped a value, pulse, or low-strength threshold: " + expected);
            }
        }
        for (int i = 0; i < 25; i++) motion.frame(now += 20);
        if (motion.fill() != 1 || Math.abs(motion.warningScale(now) - 1) > 0.001f) {
            throw new IllegalStateException("Strength ring or warning pulse did not settle at full strength");
        }
        motion.sync(28, 30, now);
        if (motion.displayed() != 28) throw new IllegalStateException("Spending strength did not update the number");
    }
}
