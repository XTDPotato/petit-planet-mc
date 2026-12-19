package xbgd;

import java.util.Comparator;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.network.PacketDistributor;

final class Fishing {
    static final String SEEN = "xbgd_fishing_guide_seen";
    static final String CAUGHT_SPECIES = "xbgd_caught_aquatic_species", SKIP_INSPECT = "xbgd_skip_fish_inspection";
    static final double RADIUS = .5, REACH = 14;
    static final int RETURN_TICKS = 26;
    private static final int INSPECT_TIMEOUT = 20 * 600;
    private static final double SHADOW_MOUTH = 6.2 / 16;
    record Land(Vec3 point, boolean quick) implements CustomPacketPayload {
        static final Type<Land> TYPE = new Type<>(Xbgd.id("cast_point"));
        static final StreamCodec<RegistryFriendlyByteBuf,Land> CODEC = StreamCodec.of((b,v)->{
            b.writeBoolean(v.quick);
            b.writeNullable(v.point, (buf, point)->buf.writeVec3(point));
        }, b->{
            boolean quick=b.readBoolean();
            return new Land(b.readNullable(buf->buf.readVec3()), quick);
        });
        Land(Vec3 point){this(point,false);}
        public Type<Land> type(){return TYPE;}
    }
    record Catch(int fishId, boolean school, ItemStack stack, FishingCatch.Display display) implements CustomPacketPayload {
        static final Type<Catch> TYPE = new Type<>(Xbgd.id("fishing_catch"));
        static final StreamCodec<RegistryFriendlyByteBuf, Catch> CODEC = StreamCodec.of((b, v) -> {
            b.writeVarInt(v.fishId); b.writeBoolean(v.school);
            ItemStack.STREAM_CODEC.encode(b, v.stack); b.writeEnum(v.display);
        }, b -> new Catch(b.readVarInt(), b.readBoolean(), ItemStack.STREAM_CODEC.decode(b),
                b.readEnum(FishingCatch.Display.class)));
        public Type<Catch> type() { return TYPE; }
    }
    private static final class Cast {
        Vec3 point, anchor;
        Vec3 approachStart, approachDirection, runOrigin, runDirection;
        SurfaceFish fish;
        AquaticCatalog species;
        FishingStruggle.Profile struggle;
        long start, approach, bite, hooked;
        int riverBonusTenths;
        FishingReel reel;
        boolean fishHadAi, controlledFish;
        float facing, hookYaw;
        double releaseDistance, releaseSide, turnSeed, initialLineLength;
    }
    private static final WeakHashMap<ServerPlayer,Cast> casts = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer,Long> retractUntil = new WeakHashMap<>();
    private record Inspection(int fishId, long until, boolean mandatory, CatchJournal.Notice notice) {}
    private static final WeakHashMap<ServerPlayer,Inspection> inspections = new WeakHashMap<>();
    static boolean busy(ServerPlayer player){
        long now=player.level().getGameTime();
        return casts.containsKey(player) || now<retractUntil.getOrDefault(player,0L)
                || inspections.containsKey(player);
    }
    static void discover(ServerPlayer p) {
        if (p.getPersistentData().getBoolean(SEEN)) return;
        p.getPersistentData().putBoolean(SEEN,true);
        DialogChannel.send(p,"guide","first","");
    }

    static void clear(ServerPlayer p) {
        releaseTarget(casts.remove(p));
        retractUntil.remove(p);
        inspections.remove(p);
    }

    static void stopInspection(ServerPlayer p) {
        var inspection = inspections.remove(p);
        if (inspection != null) DialogChannel.send(p, "cast", "skip_inspection", Integer.toString(inspection.fishId()));
    }
    static void skipInspection(ServerPlayer p) {
        var inspection = inspections.get(p);
        if (inspection != null && !inspection.mandatory()) stopInspection(p);
    }
    static void completeInspection(ServerPlayer p, int fishId) {
        var inspection = inspections.get(p);
        if (inspection != null && inspection.fishId() == fishId) {
            inspections.remove(p);
            CatchJournal.publish(p, inspection.notice());
        }
    }
    static boolean nearby(Level level, BlockPos pos) {
        for (var at : BlockPos.betweenClosed(pos.offset(-8,-4,-8),pos.offset(8,3,8)))
            if (pos.distSqr(at)<=64 && level.getFluidState(at).is(FluidTags.WATER)
                    && level.getFluidState(at.above()).isEmpty()) return true;
        return false;
    }
    static SurfaceFish target(Level level, Vec3 point) {
        var water = BlockPos.containing(point.add(0, -.035, 0));
        return level.getEntitiesOfClass(SurfaceFish.class,new AABB(point,point).inflate(RADIUS+.65,1,RADIUS+.65),
                f->f.isAlive() && f.isInWater() && (!(f instanceof FishSchool school) || school.availableForCast())
                        && inCastCircle(f,point)
                        && (level.isClientSide || !isCasting(f)) && f.canCatch(water))
                .stream().min(Comparator.comparingDouble(f->f.distanceToSqr(point))).orElse(null);
    }

    private static boolean inCastCircle(AbstractFish fish,Vec3 point){
        if(fish.position().subtract(point).horizontalDistanceSqr()<=RADIUS*RADIUS)return true;
        if(!(fish instanceof FishSchool))return false;
        for(int member=0;member<FishSchool.COUNT;member++){
            var position=FishSchool.position(fish,member,1);
            if(position.subtract(point).horizontalDistanceSqr()<=RADIUS*RADIUS)return true;
        }
        return false;
    }
    static void input(ServerPlayer p,MealNetwork.Action action) {
        Cast c=casts.get(p);
        if(action==MealNetwork.Action.ROD_CANCEL){
            if(c!=null) finish(p,"retract");
            else skipInspection(p);
            return;
        }
        if(!Showcase.holdingRod(p)||ParcelActions.busy(p))return;
        if (action == MealNetwork.Action.ROD_RELEASE) {
            if(c!=null && c.reel!=null) c.reel.release();
            return;
        }
        if(action!=MealNetwork.Action.ROD_PRESS)return;
        long now=p.level().getGameTime();
        if(c==null){
            if(!canStart(p))return;
            if(!nearby(p.level(),p.blockPosition())){DialogChannel.send(p,"cast","shake","");return;}
            start(p);
            DialogChannel.send(p,"cast","aim","");
        }else if(c.reel!=null){
            c.reel.press();
        }else if(c.bite>0 && now-c.bite<20 && c.fish!=null && c.fish.isAlive()){
            int schoolId = -1;
            if (c.fish instanceof FishSchool school) {
                if (!splitHookedFish(p, c, school)) {
                    escape(p,c,"missed");
                    return;
                }
                schoolId = school.getId();
            }
            c.reel=new FishingReel(c.struggle);
            c.hooked=now;
            c.initialLineLength=lineLength(p,c.fish);
            c.runOrigin=c.fish.position();
            c.runDirection=c.runOrigin.subtract(p.position()).multiply(1,0,1).normalize();
            if(c.runDirection.lengthSqr()<1e-6)c.runDirection=Vec3.directionFromRotation(0,c.facing);
            if(c.struggle.dartWidth>0)c.turnSeed=p.getRandom().nextDouble();
            c.hookYaw=c.fish.getYHeadRot();
            DialogChannel.send(p,"cast","hook",c.fish.getId()+" "+c.struggle.name()+" "+schoolId);
            splash(p,c,7);
        }
    }

    private static boolean splitHookedFish(ServerPlayer player, Cast cast, FishSchool school) {
        var fish=Xbgd.MEDIUM_FISH.get().create(player.level());
        if (fish==null) return false;
        fish.getAttribute(Attributes.SCALE).setBaseValue(FishSchool.SCALE);
        fish.copyCatchIdentity(school,cast.species);
        fish.setPos(school.sampledPosition(FishSchool.SURVIVOR, 1));
        fish.setNoAi(true);
        face(fish,cast.point.subtract(fish.position()));
        if (!player.serverLevel().addFreshEntity(fish)) return false;
        school.consume();
        cast.fish=fish;
        cast.controlledFish=cast.fishHadAi=true;
        return true;
    }

    private static boolean canStart(ServerPlayer p){
        return p.isAlive() && !p.isSpectator() && Showcase.holdingRod(p) && !busy(p)
                && Exhaustion.onPress(p, Xbgd.state(p).strength() > 1);
    }

    private static Cast start(ServerPlayer p){
        var cast=new Cast();
        cast.anchor=p.position();
        cast.start=p.level().getGameTime();
        cast.facing=p.getYRot();
        casts.put(p,cast);
        return cast;
    }

    private static void award(ServerPlayer p,Cast c){
        if (!Showcase.holdingRod(p) || c.fish == null || !c.fish.isAlive() || c.fish.level() != p.level()
                || c.species == null) {
            finish(p, "escape");
            return;
        }
        if (!casts.remove(p, c)) return;
        var fish=c.fish;
        boolean school = fish instanceof FishSchool;
        var species=c.species;
        var stack = species.caught(p.getRandom());
        if (fish.catchQuality(species) == CatchQuality.RADIANT) CatchQuality.applyRadiant(stack);
        int quality = CatchQuality.override(stack, species.quality());
        int length = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("size");
        var tags = p.getPersistentData();
        var caught = tags.getCompound(CAUGHT_SPECIES);
        var display = FishingCatch.display(!caught.getBoolean(species.id()), tags.getBoolean(SKIP_INSPECT),
                quality, length);
        var notice = CatchJournal.notice(p, stack, caught.getBoolean(species.id()));
        caught.putBoolean(species.id(), true);
        tags.put(CAUGHT_SPECIES, caught);
        var bag=Xbgd.backpack(p);bag.add(stack);Xbgd.saveBackpack(p,bag);
        splash(p,c,18);
        long now = p.level().getGameTime();
        retractUntil.put(p, now + RETURN_TICKS);
        if (display.inspects())
            inspections.put(p, new Inspection(fish.getId(), now + INSPECT_TIMEOUT, quality == CatchQuality.RADIANT, notice));
        // Establish the render handoff before the entity removal or school update arrives.
        PacketDistributor.sendToPlayer(p, new Catch(fish.getId(), school, stack, display));
        if (!display.inspects()) CatchJournal.publish(p, notice);
        if (fish instanceof FishSchool group) group.consume();
        else fish.discard();
        releaseTarget(c);
        MealNetwork.sync(p,Xbgd.state(p));
    }

    private static void reel(ServerPlayer p, Cast c){
        if(!c.fish.isAlive()||c.fish.level()!=p.level()){finish(p,"escape");return;}
        long elapsed=p.level().getGameTime()-c.hooked;
        var reel=c.reel;
        int bonus = c.species.sea() && c.fish.catchQuality(c.species) >= 3
                ? MealBonuses.tier(p, MealBonus.Kind.FISHING) : 0;
        var result=reel.tick(MealBonuses.seaReelMultiplier(bonus));
        if(result==FishingReel.Result.CAUGHT){award(p,c);return;}
        if(result!=FishingReel.Result.ACTIVE){
            sendPull(p,c,elapsed);
            escape(p,c,result==FishingReel.Result.OVERLOAD?"overload":"slack");
            return;
        }
        double surgeAge=FishingStruggle.surgeAge(elapsed);
        var run=FishingStruggle.sample(reel.profile,surgeAge,reel.tension(),reel.progress(),reel.pulling());
        Vec3 before=c.fish.position();
        Vec3 relative=before.subtract(c.runOrigin);
        Vec3 across=new Vec3(c.runDirection.z,0,-c.runDirection.x);
        double current=FishingStruggle.startDistance()+relative.dot(c.runDirection);
        double side=relative.dot(across);
        if(reel.releasedTicks()==1){c.releaseDistance=current;c.releaseSide=side;}
        double distance=reel.pulling()?run.distance()
                :FishingStruggle.releasedDistance(reel.profile,c.releaseDistance,reel.releasedTicks());
        double lateral=reel.profile.dartWidth==0?0:reel.pulling()
                ? FishingStruggle.dartOffset(reel.profile,surgeAge,c.turnSeed)
                : FishingStruggle.releasedOffset(c.releaseSide,reel.releasedTicks());
        Vec3 movement=c.runDirection.scale(distance-current).add(across.scale(lateral-side));
        double step=FishingStruggle.stepDistance(0,movement.length(),reel.pulling());
        if(step>1e-4){
            Vec3 at=swimStep(c.fish,before,movement.normalize().scale(step));
            if(!at.equals(before)){
                c.fish.setPos(at.x,at.y,at.z);
                if(elapsed%4==0 && run.kick()>.48f){
                    p.serverLevel().sendParticles(ParticleTypes.SPLASH,at.x,at.y+FishingStruggle.SWIM_DEPTH,
                            at.z,5,.15,.02,.12,.075);
                }
            }
        }
        // Turn into a dart without turning back toward the player during counterpull.
        double actualSide=c.fish.position().subtract(before).dot(across);
        float yaw=(float)Math.toDegrees(Math.atan2(-c.runDirection.x,c.runDirection.z)-Math.atan2(actualSide,.15));
        face(c.fish,Mth.rotLerp(Math.clamp(elapsed / 5f,0,1),c.hookYaw,yaw));
        c.fish.setDeltaMovement(Vec3.ZERO);
        if((elapsed&1)==0)sendPull(p,c,elapsed);
    }

    private static void sendPull(ServerPlayer p, Cast c, long elapsed){
        var reel=c.reel;
        int load=FishingReel.lineLoad(reel.tension(),lineLength(p,c.fish)-c.initialLineLength);
        DialogChannel.send(p,"cast","pull",reel.progress()+" "+reel.tension()+" "+reel.warning()+" "+elapsed+" "+load);
    }

    private static double lineLength(ServerPlayer p, AbstractFish fish){
        return fish.position().subtract(p.position()).horizontalDistance();
    }

    private static Vec3 swimStep(AbstractFish fish,Vec3 start,Vec3 step){
        var level=fish.level();
        Vec3 reached=start;
        // Sweep in short increments so even thin underwater obstacles stop a run.
        for(int i=1;i<=5;i++){
            Vec3 xz=start.add(step.scale(i/5.));
            var block=BlockPos.containing(xz);
            if(level.getFluidState(block.above()).is(FluidTags.WATER))block=block.above();
            var fluid=level.getFluidState(block);
            if(!fluid.is(FluidTags.WATER)||!level.getFluidState(block.above()).isEmpty())break;
            double y=block.getY()+fluid.getHeight(level,block)-FishingStruggle.SWIM_DEPTH;
            Vec3 next=new Vec3(xz.x,y,xz.z);
            if(Math.abs(y-start.y)>.26 || !level.getFluidState(BlockPos.containing(next)).is(FluidTags.WATER)
                    || !level.noCollision(fish,fish.getBoundingBox().move(next.subtract(start))))break;
            reached=next;
        }
        return reached;
    }

    private static void splash(ServerPlayer p,Cast c,int count){
        Vec3 at=c.reel==null?c.point:c.fish.position().add(0,FishingStruggle.SWIM_DEPTH,0);
        p.serverLevel().sendParticles(ParticleTypes.SPLASH,at.x,at.y,at.z,count,.12,.06,.12,.03);
    }

    private static void escape(ServerPlayer p,Cast c,String cause){
        finish(p,"escape",cause);
        if(c.fish!=null && c.fish.isAlive()){
            if (c.runDirection != null) {
                Vec3 before=c.fish.position();
                Vec3 at=swimStep(c.fish,before,c.runDirection.scale(.32 * FishingStruggle.ESCAPE_SPEED));
                face(c.fish,c.facing);
                c.fish.setDeltaMovement(at.subtract(before).multiply(1,0,1));
                return;
            }
            var away=c.fish.position().subtract(p.position()).multiply(1,0,1).normalize();
            c.fish.setDeltaMovement(away.scale(.32 * FishingStruggle.ESCAPE_SPEED));
        }
    }
    static void land(ServerPlayer p, Land request){
        var c=casts.get(p);
        if(!Showcase.holdingRod(p)||ParcelActions.busy(p)||!p.isAlive()||p.isSpectator())return;
        if(c==null ? !request.quick || !canStart(p) : c.point!=null)return;
        Vec3 surface=castSurface(p,request.point);
        if(surface==null || (c==null && !nearby(p.level(),p.blockPosition()))){
            if(request.quick)casts.remove(p);
            else finish(p,"retract");
            DialogChannel.send(p,"cast","shake","");
            return;
        }
        if(c==null)c=start(p);
        var level=p.level();
        c.point=surface; c.fish=target(level,surface);
        var offset=surface.subtract(p.position());
        if(offset.horizontalDistanceSqr()>1e-6)c.facing=(float)Math.toDegrees(Math.atan2(-offset.x,offset.z));
        DialogChannel.send(p,"cast","wait",surface.x+" "+surface.y+" "+surface.z);
    }

    static Vec3 castSurface(Player p, Vec3 point){
        if(point==null||!Double.isFinite(point.lengthSqr())||p.getEyePosition().distanceToSqr(point)>REACH*REACH)return null;
        var level=p.level();
        var block=BlockPos.containing(point.add(0,-.035,0));
        var fluid=level.getFluidState(block);
        if(!fluid.is(FluidTags.WATER)||!level.getFluidState(block.above()).isEmpty())return null;
        var surface=new Vec3(point.x,block.getY()+fluid.getHeight(level,block),point.z);
        var hit=level.clip(new ClipContext(p.getEyePosition(),surface.add(0,.04,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        return hit.getType()==HitResult.Type.MISS?surface:null;
    }
    private static void finish(ServerPlayer p,String reason){
        finish(p,reason,"");
    }
    private static void finish(ServerPlayer p,String reason,String data){
        releaseTarget(casts.remove(p));
        if(!reason.equals("idle"))retractUntil.put(p,p.level().getGameTime()+RETURN_TICKS);
        DialogChannel.send(p,"cast",reason,data);
    }

    private static void releaseTarget(Cast cast) {
        if(cast==null || cast.fish==null) return;
        cast.fish.getNavigation().stop();
        if(cast.controlledFish && cast.fish.isAlive())cast.fish.setNoAi(!cast.fishHadAi);
        if(cast.fish instanceof FishSchool school) school.resumeSwimming();
    }
    static void tick(ServerPlayer p){
        long now=p.level().getGameTime();
        var inspection = inspections.get(p);
        if (inspection != null && (now >= inspection.until() || !p.isAlive() || !Showcase.holdingRod(p)))
            stopInspection(p);
        Cast c=casts.get(p); if(c==null)return;
        if(!Showcase.holdingRod(p)||!p.isAlive()||p.distanceToSqr(c.anchor)>1||now-c.start>=600){finish(p,"idle");return;}
        float yaw=c.point==null?p.getYRot():c.facing;
        p.setYBodyRot(yaw);
        p.setYHeadRot(yaw);
        if(c.point==null)return;
        if(c.reel!=null){reel(p,c);return;}
        if(c.bite>0){if(now-c.bite>=20)escape(p,c,"missed");return;}
        if(c.fish==null){
            if(now%8==0)c.fish=target(p.level(),c.point);
            return;
        }
        if(!c.fish.isAlive()||c.fish.distanceToSqr(c.point)>36){finish(p,"escape");return;}
        var dest=c.point.add(0,-.35,0);
        if(c.approach==0){
            c.species=c.fish.catchSpecies(BlockPos.containing(c.point.add(0,-.035,0)));
            if(c.species==null){c.fish=null;return;}
            c.approach=now;
            c.approachStart=c.fish.position();
            c.approachDirection=c.approachStart.subtract(dest).multiply(1,0,1).normalize();
            if(c.approachDirection.lengthSqr()<.01)
                c.approachDirection=Vec3.directionFromRotation(0,c.fish.getYRot()).scale(-1);
            if(c.fish instanceof FishSchool school)
                school.gather(dest,now,Math.atan2(c.approachDirection.z,c.approachDirection.x));
            else {
                c.fishHadAi=!c.fish.isNoAi();
                c.controlledFish=true;
                c.fish.getNavigation().stop();
                c.fish.setNoAi(true);
                face(c.fish,c.approachDirection.scale(-1));
            }
        }
        if(c.approach!=0){
            long elapsed=now-c.approach;
            if (!c.species.sea()) {
                int bonus = MealBonuses.tier(p, MealBonus.Kind.FISHING);
                c.riverBonusTenths += MealBonuses.riverBiteBoost(c.fish.catchQuality(c.species), bonus);
                elapsed += c.riverBonusTenths / 10;
            }
            boolean school=c.fish instanceof FishSchool;
            if(school && elapsed>=FishSchoolTiming.BITE_TICK){
                DialogChannel.send(p,"cast","tap","");
                bite(p,c,now);
                return;
            }
            if(school){
                if(FishSchoolTiming.splashAt(elapsed)){
                    DialogChannel.send(p,"cast","tap","");
                    splash(p,c,3);
                }
                dest=c.approachStart.lerp(dest,FishSchoolTiming.gather(elapsed));
            }else{
                double remaining=FishingStruggle.tapDistance(elapsed,mouthReach(c.fish));
                Vec3 contact=dest.add(c.approachDirection.scale(remaining)).add(0,.09,0);
                if(elapsed<FishingStruggle.APPROACH_TICKS)
                    contact=c.approachStart.lerp(contact,elapsed/(double)FishingStruggle.APPROACH_TICKS);
                Vec3 center=c.fish.position();
                Vec3 move=contact.subtract(center);
                for(int i=1;i<=5;i++){
                    Vec3 next=center.add(move.scale(i/5.));
                    if(!p.level().getFluidState(BlockPos.containing(next)).is(FluidTags.WATER)
                            || !p.level().noCollision(c.fish,c.fish.getBoundingBox().move(next.subtract(c.fish.position()))))break;
                    c.fish.setPos(next.x,next.y,next.z);
                }
                c.fish.setDeltaMovement(Vec3.ZERO);
                if(elapsed>=FishingStruggle.BITE_TICK)bite(p,c,now);
                else if(elapsed>=FishingStruggle.APPROACH_TICKS
                        && (elapsed-FishingStruggle.APPROACH_TICKS)%FishingStruggle.TAP_TICKS==FishingStruggle.TAP_TICKS/2)
                    splash(p,c,3);
                return;
            }
        }
        moveFish(c.fish,dest);
    }

    private static void moveFish(AbstractFish fish,Vec3 destination){
        fish.getNavigation().moveTo(destination.x,destination.y,destination.z,.7);
        fish.setDeltaMovement(fish.getDeltaMovement().scale(.35).add(destination.subtract(fish.position()).scale(.28)));
    }

    private static void bite(ServerPlayer p,Cast c,long now){
        var random=p.getRandom();
        int quality=c.fish.catchQuality(c.species);
        c.struggle=FishingStruggle.select(c.species.sea(),quality,random.nextDouble(),random.nextDouble());
        c.bite=now;
        DialogChannel.send(p,"cast","bite",Integer.toString(c.fish.getId()));
        splash(p,c,12);
    }

    static float shadowScale(AbstractFish fish){
        return fish instanceof SurfaceFish surface ? surface.silhouetteScale() : fish.getScale();
    }

    static double mouthReach(AbstractFish fish){ return SHADOW_MOUTH*shadowScale(fish); }

    private static void face(AbstractFish fish,Vec3 forward){
        face(fish,(float)Math.toDegrees(Math.atan2(-forward.x,forward.z)));
    }

    private static void face(AbstractFish fish,float yaw){
        fish.setYRot(yaw);
        fish.setYBodyRot(yaw);
        fish.setYHeadRot(yaw);
    }

    static boolean isCasting(AbstractFish fish){
        for(var cast:casts.values())if(cast.fish==fish)return true;
        return false;
    }
}
