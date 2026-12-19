package xbgd;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.geometry.IGeometryBakingContext;
import net.neoforged.neoforge.client.model.geometry.IGeometryLoader;
import net.neoforged.neoforge.client.model.geometry.IUnbakedGeometry;

record ItemStyleModel(BlockModel classic, BlockModel detailed) implements IUnbakedGeometry<ItemStyleModel> {
    static void register(ModelEvent.RegisterGeometryLoaders event) {
        IGeometryLoader<ItemStyleModel> loader = ItemStyleModel::read;
        event.register(Xbgd.id("item_style"), loader);
    }

    private static ItemStyleModel read(JsonObject json, JsonDeserializationContext context) {
        BlockModel classic = context.deserialize(GsonHelper.getAsJsonObject(json, "classic"), BlockModel.class);
        BlockModel detailed = context.deserialize(GsonHelper.getAsJsonObject(json, "detailed"), BlockModel.class);
        return new ItemStyleModel(classic, detailed);
    }

    @Override
    public void resolveParents(Function<ResourceLocation, UnbakedModel> models, IGeometryBakingContext context) {
        classic.resolveParents(models);
        detailed.resolveParents(models);
    }

    @Override
    public BakedModel bake(IGeometryBakingContext context, ModelBaker baker,
            Function<Material, TextureAtlasSprite> sprites, ModelState state, ItemOverrides overrides) {
        BakedModel classicModel = classic.bake(baker, classic, sprites, state, context.useBlockLight());
        BakedModel detailedModel = detailed.bake(baker, detailed, sprites, state, context.useBlockLight());
        return new BakedModelWrapper<BakedModel>(detailedModel) {
            @Override
            public BakedModel applyTransform(ItemDisplayContext view, PoseStack pose, boolean leftHand) {
                BakedModel selected = PlanetSettings.detailedItemModels() ? detailedModel : classicModel;
                return selected.applyTransform(view, pose, leftHand);
            }
        };
    }
}
