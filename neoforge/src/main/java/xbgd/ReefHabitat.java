package xbgd;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

final class ReefHabitat {
    private static final int CHECK_INTERVAL = 20;
    private static final int RETRY_TICKS = 20 * 15;
    private static final float OCCUPANCY_CHANCE = .35f;
    private static final int REPOPULATE_TICKS = 2 * 60 * 20;
    static final int QUIET_TICKS = 40;
    static final int EXTEND_TICKS = 24;
    static final int RETRACT_TICKS = 6;
    static final int PEEK_TICKS = 72;
    static final String PEEK = "animation.shore_prawn.reef_peek";
    static final String HIDE = "animation.shore_prawn.reef_hide";
    private static final String OWNER = "xbgd_reef_owner", HOLE = "xbgd_reef_hole";
    private static final List<Opening> SINGLE = List.of(new Opening(0, .43, 0, 1));
    private static final List<Opening> DOUBLE = List.of(new Opening(0, -.82, 0, -1), new Opening(-.82, 0, -1, 0));
    private static final List<Opening> TRIPLE = List.of(new Opening(0, -.82, 0, -1),
            new Opening(.82, -.25, 1, 0), new Opening(0, .82, 0, 1));
    private static final List<Opening> LOW = List.of(new Opening(3d / 16, -10d / 16, 0, -1),
            new Opening(-12d / 16, -1d / 16, -1, 0));
    private static final List<Opening> CAP = List.of(new Opening(.25, -.75, 0, -1),
            new Opening(.75, 0, 1, 0), new Opening(-.25, .75, 0, 1));

    private record Opening(Vec3 offset, Vec3 outward) {
        Opening(double x, double z, int outwardX, int outwardZ) {
            this(new Vec3(x, .04, z), new Vec3(outwardX, 0, outwardZ));
        }
    }

    private ReefHabitat() {}

    static boolean item(ItemStack stack) {
        return !openings(stack).isEmpty();
    }

    private static List<Opening> openings(ItemStack stack) {
        if (stack.is(Xbgd.SHORE_REEF_SINGLE.get())) return SINGLE;
        if (stack.is(Xbgd.SHORE_REEF.get())) return DOUBLE;
        if (stack.is(Xbgd.SHORE_REEF_TRIPLE.get())) return TRIPLE;
        if (stack.is(Xbgd.SHORE_REEF_LOW.get())) return LOW;
        if (stack.is(Xbgd.SHORE_REEF_CAP.get())) return CAP;
        return List.of();
    }

    static int holeCount(ItemStack stack) {
        return openings(stack).size();
    }

    static Vec3 opening(ItemStack stack, Vec3 center, float yaw, int index) {
        return center.add(rotated(openings(stack).get(index).offset, yaw));
    }

    static Vec3 opening(Vec3 center, float yaw, int index) {
        return opening(Xbgd.SHORE_REEF.get().getDefaultInstance(), center, yaw, index);
    }

    private static Vec3 rotated(Vec3 offset, float yaw) {
        return offset.yRot((float)Math.toRadians(180 - yaw));
    }

    static boolean canReside(ShoreSpecies species) {
        return species != null && (PrawnBurrow.applies(species.motion)
                || species.motion == ShoreMotion.LOBSTER && !LobsterCharge.applies(species));
    }

    static List<ShoreSpecies> eligibleShrimp(ServerLevel level, BlockPos pos) {
        return ShoreSpecies.eligibleOnBank(level, pos, ReefHabitat::canReside);
    }

    static void tick(GroundParcel reef, ServerLevel level) {
        long now = level.getGameTime();
        if (Math.floorMod(now + reef.getId(), CHECK_INTERVAL) != 0
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || level.getNearestPlayer(reef.getX(), reef.getY(), reef.getZ(), 32, false) == null) return;

        var slots = reef.getPersistentData();
        for (int i = 0; i < holeCount(reef.display()); i++) {
            if (slots.hasUUID(residentKey(i))) {
                // Entities on opposite sides of a chunk border can reload at different times.
                if (level.getEntity(slots.getUUID(residentKey(i))) != null) {
                    slots.remove(cooldownKey(i));
                    continue;
                }
                var mouth = opening(reef.display(), reef.position(), reef.getYRot(), i);
                if (!level.isPositionEntityTicking(BlockPos.containing(mouth))) continue;
                if (!slots.contains(cooldownKey(i))) slots.putLong(cooldownKey(i), now + REPOPULATE_TICKS);
                if (now < slots.getLong(cooldownKey(i))) continue;
                slots.remove(residentKey(i));
            }
            if (now < slots.getLong(cooldownKey(i))) continue;
            if (spawn(reef, level, i, level.random.nextFloat()))
                slots.remove(cooldownKey(i));
            else slots.putLong(cooldownKey(i), now + RETRY_TICKS);
        }
    }

    static boolean spawn(GroundParcel reef, ServerLevel level, int hole, float roll) {
        var slots = reef.getPersistentData();
        if (roll >= OCCUPANCY_CHANCE || slots.hasUUID(residentKey(hole))
                || level.getGameTime() < slots.getLong(cooldownKey(hole))) return false;
        var stack = reef.display();
        float reefYaw = reef.getYRot();
        Vec3 mouth = opening(stack, reef.position(), reefYaw, hole);
        BlockPos cell = BlockPos.containing(mouth);
        if (!level.isPositionEntityTicking(cell)) return false;
        var species = ShoreSpecies.selectOnBank(level, cell, ReefHabitat::canReside);
        if (species == null) return false;
        var shrimp = species.entity.get().create(level);
        if (shrimp == null) return false;
        Vec3 out = rotated(openings(stack).get(hole).outward, reefYaw);
        float yaw = (float)Math.toDegrees(Math.atan2(-out.x, out.z));
        shrimp.moveTo(mouth, yaw, 0);
        if (!level.noCollision(shrimp) || !EventHooks.checkSpawnPosition(shrimp, level, MobSpawnType.NATURAL)) return false;
        EventHooks.finalizeMobSpawn(shrimp, level, level.getCurrentDifficultyAt(cell), MobSpawnType.NATURAL, null);
        shrimp.setBurrowHome(reef.getUUID(), mouth);
        shrimp.setPersistenceRequired();
        shrimp.getPersistentData().putUUID(OWNER, reef.getUUID());
        shrimp.getPersistentData().putInt(HOLE, hole);
        if (!level.addFreshEntity(shrimp)) return false;
        reef.getPersistentData().putUUID(residentKey(hole), shrimp.getUUID());
        return true;
    }

    static void tickResident(ServerLevel level, ShoreCrab resident, UUID owner) {
        if (!(level.getEntity(owner) instanceof GroundParcel parcel)) {
            // A missing neighbour must never create a floating, catchable animal.
            resident.retreatIntoReef(true);
            if (resident.tickCount > 40 && level.hasChunksAt(resident.blockPosition().offset(-2, 0, -2),
                    resident.blockPosition().offset(2, 0, 2))) resident.discard();
            return;
        }
        int index = resident.getPersistentData().getInt(HOLE);
        var slots = parcel.getPersistentData();
        if (!parcel.isAlive() || !parcel.reef() || index < 0 || index >= holeCount(parcel.display())
                || !slots.hasUUID(residentKey(index)) || !resident.getUUID().equals(slots.getUUID(residentKey(index)))) {
            resident.discard();
            return;
        }
        Vec3 mouth = opening(parcel.display(), parcel.position(), parcel.getYRot(), index);
        Vec3 forward = rotated(openings(parcel.display()).get(index).outward, parcel.getYRot());
        float yaw = (float)Math.toDegrees(Math.atan2(-forward.x, forward.z));
        resident.setPos(mouth);
        resident.setYRot(yaw);
        resident.setYHeadRot(yaw);
        resident.setYBodyRot(yaw);
        boolean threat = level.getNearestPlayer(mouth.x, mouth.y, mouth.z, 2.5,
                entity -> entity instanceof Player player && ShoreCapture.startlesReefLife(player)
                        && resident.hasLineOfSight(player)) != null;
        resident.retreatIntoReef(threat);
    }

    static void residentRemoved(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getEntity().getRemovalReason() == null
                || !event.getEntity().getRemovalReason().shouldDestroy()) return;
        if (event.getEntity() instanceof GroundParcel parcel && parcel.reef()) {
            var slots = parcel.getPersistentData();
            for (int i = 0; i < holeCount(parcel.display()); i++) {
                if (slots.hasUUID(residentKey(i)) && level.getEntity(slots.getUUID(residentKey(i))) instanceof ShoreCrab resident)
                    resident.discard();
            }
            return;
        }
        if (!(event.getEntity() instanceof ShoreCrab shrimp)) return;
        var tag = shrimp.getPersistentData();
        if (!tag.hasUUID(OWNER) || !(level.getEntity(tag.getUUID(OWNER)) instanceof GroundParcel reef) || !reef.reef())
            return;
        int hole = tag.getInt(HOLE);
        var slots = reef.getPersistentData();
        if (hole < 0 || hole >= holeCount(reef.display()) || !slots.hasUUID(residentKey(hole))
                || !slots.getUUID(residentKey(hole)).equals(shrimp.getUUID())) return;
        slots.remove(residentKey(hole));
        slots.putLong(cooldownKey(hole), level.getGameTime() + REPOPULATE_TICKS);
    }

    private static String residentKey(int hole) { return "xbgd_reef_resident_" + hole; }
    private static String cooldownKey(int hole) { return "xbgd_reef_cooldown_" + hole; }
}
