package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

final class ClientCropEffects implements BlockEntityRenderer<SeasonCrop.Plot> {
    private static final String WIND = "animation.crop.wind";
    private static final ModelResourceLocation WITHERED = plant("withered");
    private static final ModelResourceLocation[][][] PLANTS = new ModelResourceLocation[SeasonCrop.cultivarIds().size()][][];
    private final BlockEntityRendererProvider.Context context;

    ClientCropEffects(BlockEntityRendererProvider.Context context) {
        this.context = context;
    }

    static void registerParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(SeasonCrop.SPARKLE.get(),
                sprites -> (type, level, x, y, z, vx, vy, vz) -> new CropSparkle(level, x, y, z, sprites));
    }

    static void particles(Level level, BlockPos pos, BlockState state) {
        long phase = level.getGameTime() + pos.asLong() * 31;
        boolean shine = SeasonCrop.ripe(state) && phase % 50 == 0;
        boolean drip = state.getValue(SeasonCrop.WATERED) && !state.getValue(SeasonCrop.WILD) && phase % 83 == 0;
        if (!shine && !drip) return;
        var player = Minecraft.getInstance().player;
        if (player == null || !inRange(player.position(), pos, PlanetSettings.cropEffectRadius())) return;
        var random = level.random;
        if (shine) {
            double bearing = random.nextDouble() * Math.TAU;
            double offset = .34 + random.nextDouble() * .14;
            level.addParticle(SeasonCrop.SPARKLE.get(), pos.getX() + .5 + Math.cos(bearing) * offset,
                    pos.getY() + .28 + random.nextDouble() * .46, pos.getZ() + .5 + Math.sin(bearing) * offset, 0, 0, 0);
        }
        if (drip) {
            level.addParticle(ParticleTypes.FALLING_WATER, pos.getX() + .28 + random.nextDouble() * .44,
                    pos.getY() + (state.getValue(SeasonCrop.STAGE) == SeasonCrop.SPROUT ? .24 : .48),
                    pos.getZ() + .28 + random.nextDouble() * .44, 0, 0, 0);
        }
    }

    static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(WITHERED);
        var crops = SeasonCrop.cultivarIds();
        for (int family = 0; family < crops.size(); family++) {
            String crop = crops.get(family);
            var models = new ModelResourceLocation[SeasonCrop.REGROWING + 1][];
            models[SeasonCrop.SPROUT] = new ModelResourceLocation[] {plant(crop + "_sprout")};
            models[SeasonCrop.GROWING] = new ModelResourceLocation[] {plant(crop + "_growing")};
            models[SeasonCrop.REGROWING] = SeasonCrop.harvests(family) > 1
                    ? new ModelResourceLocation[] {plant(crop + "_regrowing")} : models[SeasonCrop.GROWING];
            models[SeasonCrop.RIPE] = new ModelResourceLocation[15];
            event.register(models[0][0]);
            event.register(models[1][0]);
            if (SeasonCrop.harvests(family) > 1) event.register(models[SeasonCrop.REGROWING][0]);
            for (int variant = 0; variant < 5; variant++) {
                for (int count = 1; count <= 3; count++) {
                    int shown = CropHarvest.multiple(variant) ? count : 1;
                    var key = plant(crop + "_ripe_" + variant + "_" + shown);
                    models[2][variant * 3 + count - 1] = key;
                    if (count == shown) event.register(key);
                }
            }
            PLANTS[family] = models;
        }
    }

    private static ModelResourceLocation plant(String name) {
        return ModelResourceLocation.standalone(Xbgd.id("block/crops/" + name + "_plant"));
    }

    static boolean inRange(Vec3 player, BlockPos pos, int radius) {
        return radius > 0 && pos.distToCenterSqr(player.x, player.y, player.z) <= radius * radius;
    }

    @Override
    public int getViewDistance() {
        return (Minecraft.getInstance().options.getEffectiveRenderDistance() + 1) * 16;
    }

    @Override
    public void render(SeasonCrop.Plot plot, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (!(plot.getBlockState().getBlock() instanceof SeasonCrop crop) || plot.getLevel() == null) return;
        var state = plot.getBlockState();
        var pos = plot.getBlockPos();
        int stage = state.getValue(SeasonCrop.STAGE);
        int selection = stage == SeasonCrop.RIPE ? state.getValue(SeasonCrop.FRUIT_VARIANT) * 3
                + state.getValue(SeasonCrop.FRUIT_COUNT) - 1 : 0;
        var key = stage == SeasonCrop.WITHERED ? WITHERED : PLANTS[crop.family()][stage][selection];
        var client = Minecraft.getInstance();
        var model = client.getModelManager().getModel(key);
        var player = client.player;
        boolean wind = stage != SeasonCrop.WITHERED && player != null
                && inRange(player.position(), pos, PlanetSettings.cropEffectRadius());
        if (wind) {
            float phase = ((plot.getLevel().getGameTime() + (pos.hashCode() & 63)) % 84 + partial) / 84;
            pose.pushPose();
            pose.translate(0.5, 0.0, 0.5);
            pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(WIND, "plant", phase, 0)));
            pose.mulPose(Axis.ZP.rotationDegrees(-CreatureClips.rotation(WIND, "plant", phase, 2)));
            pose.translate(-0.5, 0.0, -0.5);
        }
        context.getBlockRenderDispatcher().getModelRenderer().renderModel(pose.last(),
                buffers.getBuffer(Sheets.cutoutBlockSheet()), state, model, 1, 1, 1, light, overlay);
        if (wind) pose.popPose();
    }
}
