package xbgd;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;

final class CropSparkle extends TextureSheetParticle {
    private final BlockPos origin;
    private final Block crop;

    CropSparkle(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
        super(level, x, y, z);
        // ClientCropEffects emits within 0.48 blocks of the plant's center.
        origin = BlockPos.containing(x, y, z);
        crop = level.getBlockState(origin).getBlock();
        hasPhysics = false;
        lifetime = 13;
        quadSize = .13f + random.nextFloat() * .065f;
        alpha = 0;
        pickSprite(sprites);
    }

    private boolean stillRipe() {
        var state = level.getBlockState(origin);
        return state.is(crop) && SeasonCrop.ripe(state);
    }

    @Override public void tick() {
        if (!stillRipe()) {
            remove();
            return;
        }
        super.tick();
        alpha = pulse(age);
    }

    @Override public float getQuadSize(float partial) {
        if (!stillRipe()) return 0;
        return quadSize * (.25f + .75f * pulse(age + partial));
    }

    private float pulse(float elapsed) {
        return MealArt.smooth(elapsed / 4) * MealArt.smooth((lifetime - elapsed) / 8);
    }

    @Override protected int getLightColor(float partial) {
        return LightTexture.FULL_BRIGHT;
    }

    @Override public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }
}
