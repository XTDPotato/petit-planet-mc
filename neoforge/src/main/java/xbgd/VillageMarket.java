package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** A small produce stand and seed shop in an unoccupied part of a village chunk. */
final class VillageMarket extends Feature<NoneFeatureConfiguration> {
    VillageMarket() { super(NoneFeatureConfiguration.CODEC); }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        var level=ctx.level();
        var chunk=level.getChunk(ctx.origin());
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var here=chunk.getPos();
        boolean village=false;
        for(var ref:chunk.getAllReferences().entrySet()){
            if(!registry.wrapAsHolder(ref.getKey()).is(StructureTags.VILLAGE))continue;
            for(long start:ref.getValue()){
                var villagePos=new net.minecraft.world.level.ChunkPos(start);
                if(Math.abs(villagePos.x-here.x)<=2 && Math.abs(villagePos.z-here.z)<=2){
                    village=true;
                    break;
                }
            }
        }
        if(!village || ctx.random().nextInt(5)!=0)return false;
        for(int i=0;i<10;i++){
            var p=here.getBlockAt(3+ctx.random().nextInt(10),0,2+ctx.random().nextInt(11));
            var base=level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE_WG,p);
            if(build(level,base))return true;
        }
        return false;
    }

    static boolean build(net.minecraft.world.level.LevelAccessor level,BlockPos base){
        if(level.isOutsideBuildHeight(base.above(3)) || level.isOutsideBuildHeight(base.below()))return false;
        for(int x=-3;x<=3;x++)for(int z=-1;z<=2;z++){
            var p=base.offset(x,0,z);
            var soil=level.getBlockState(p.below());
            if(!soil.is(WildCropFeature.SUPPORTS) && !soil.is(Blocks.SNOW_BLOCK))return false;
            for(int y=0;y<=3;y++){
                var s=level.getBlockState(p.above(y));
                if(!s.isAir() && !s.is(Blocks.SHORT_GRASS) && !s.is(Blocks.SNOW))return false;
            }
        }
        for(int x=-3;x<=3;x++)for(int z=-1;z<=1;z++){
            var p=base.offset(x,0,z);
            put(level,p.below(),Blocks.SPRUCE_PLANKS);
            put(level,p,Blocks.AIR);
        }
        for(int i=0;i<9;i++){
            var cell=base.offset(i%3-3,i/3,0);
            level.setBlock(cell,MarketStand.BLOCK.get().defaultBlockState().setValue(MarketStand.PART,i),Block.UPDATE_CLIENTS);
            if(i!=1) clearPlaceholder(level,cell);
        }
        for(int x:new int[]{0,3})for(int y=0;y<3;y++)put(level,base.offset(x,y,0),Blocks.STRIPPED_OAK_LOG);
        for(int x=0;x<4;x++)for(int z=-1;z<=1;z++)
            put(level,base.offset(x,3,z),x%2==0?Blocks.GREEN_WOOL:Blocks.WHITE_WOOL);
        for(int x=1;x<=2;x++)put(level,base.offset(x,0,-1),Blocks.BARREL);
        put(level,base.offset(1,0,0),FarmStation.SHOP.get());
        clearPlaceholder(level,base.offset(1,0,0));
        put(level,base.offset(2,0,0),FarmStation.MIXER.get());
        put(level,base.offset(3,0,1),Blocks.HAY_BLOCK);
        put(level,base.offset(3,1,1),Blocks.LANTERN);
        return true;
    }

    // WorldGenRegion queues a dummy tag for every EntityBlock, even for static parts.
    private static void clearPlaceholder(net.minecraft.world.level.LevelAccessor level,BlockPos pos){
        if(level instanceof WorldGenLevel world)world.getChunk(pos).removeBlockEntity(pos);
    }

    private static void put(net.minecraft.world.level.LevelAccessor level,BlockPos p,Block b){
        level.setBlock(p,b.defaultBlockState(),Block.UPDATE_CLIENTS);
    }
}
