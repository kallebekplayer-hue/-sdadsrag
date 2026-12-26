package dev.cortelab;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Poderes de corte. O dano é decidido no servidor; a geometria é cortada nos clientes. */
public final class Powers {

    /** Fenda: lâmina rápida que atravessa tudo no caminho. */
    public static void rift(ServerPlayer p) {
        Vec3 dir = p.getViewVector(1);
        slash(p, p.getEyePosition(), dir, tilted(dir, p.getRandom().nextDouble() - 0.5), 24, 3, 12);
    }

    /** Retalhar: vários cortes no alvo mirado; mais cortes em alvos mais resistentes. */
    public static boolean shred(ServerPlayer p, int intensity) {
        Vec3 eye = p.getEyePosition(), dir = p.getViewVector(1);
        LivingEntity best = null;
        double near = 16;
        for (LivingEntity e : p.serverLevel().getEntitiesOfClass(LivingEntity.class,
                p.getBoundingBox().inflate(16), e -> e != p && e.isAlive())) {
            var hit = e.getBoundingBox().inflate(0.3).clip(eye, eye.add(dir.scale(16)));
            if (hit.isPresent() && hit.get().distanceTo(eye) < near) {
                near = hit.get().distanceTo(eye);
                best = e;
            }
        }
        // Sem alvo vivo, ainda corta corpos à frente.
        Vec3 center = best != null ? best.getBoundingBox().getCenter() : eye.add(dir.scale(4));
        int cuts = Mth.clamp(intensity + (best == null ? 0 : (int) (best.getMaxHealth() / 20)), 1, 10);
        float damage = best == null ? 0 : (best.getMaxHealth() * 0.15f + 2) * intensity / cuts;
        for (int i = 0; i < cuts; i++) {
            Vec3 d = center.subtract(eye).normalize();
            Vec3 normal = tilted(d, p.getRandom().nextDouble() * Math.PI);
            Vec3 point = center.add(normal.scale((p.getRandom().nextDouble() - 0.5) * 0.6));
            slash(p, point.subtract(d.scale(1.5)), d, normal, 3, 3, damage);
        }
        return best != null;
    }

    /** Corte do Horizonte: lâmina enorme que também separa blocos. */
    public static void horizon(ServerPlayer p, double roll) {
        Vec3 dir = p.getViewVector(1), eye = p.getEyePosition(), normal = tilted(dir, roll);
        slash(p, eye, dir, normal, 48, 12, 60);
        cutBlocks(p, eye, dir, normal, 48, 12, 160);
    }

    /** Normal perpendicular a dir; roll = 0 dá um corte horizontal. */
    static Vec3 tilted(Vec3 dir, double roll) {
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1e-4) side = new Vec3(1, 0, 0);
        side = side.normalize();
        Vec3 up = side.cross(dir).normalize();
        return up.scale(Math.cos(roll)).add(side.scale(Math.sin(roll)));
    }

    static void slash(ServerPlayer owner, Vec3 origin, Vec3 dir, Vec3 normal, double length, double width,
                      float damage) {
        ServerLevel level = owner.serverLevel();
        Vec3 side = dir.cross(normal).normalize();
        AABB area = new AABB(origin, origin.add(dir.scale(length))).inflate(width / 2 + 2);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, area, e -> e != owner && e.isAlive())) {
            Vec3 rel = e.getBoundingBox().getCenter().subtract(origin);
            double reach = e.getBbWidth() / 2;
            double thickness = Math.max(e.getBbHeight(), e.getBbWidth()) / 2;
            if (rel.dot(dir) < -reach || rel.dot(dir) > length + reach) continue;
            if (Math.abs(rel.dot(side)) > width / 2 + reach || Math.abs(rel.dot(normal)) > thickness) continue;
            e.invulnerableTime = 0;
            if (damage > 0) e.hurt(level.damageSources().playerAttack(owner), damage);
        }
        Network.toDimension(new Network.Event(Network.Type.SLASH, 0, origin, dir, normal, length, width),
                level.dimension());
    }

    /** Só blocos inteiros, quebráveis e sem inventário: compatibilidade cresce a partir daqui. */
    private static void cutBlocks(ServerPlayer p, Vec3 origin, Vec3 dir, Vec3 normal, double length,
                                  double width, int limit) {
        ServerLevel level = p.serverLevel();
        Vec3 side = dir.cross(normal).normalize();
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        for (double along = 2; along < length && seen.size() < limit; along += 0.7)
            for (double s = -width / 2; s <= width / 2 && seen.size() < limit; s += 0.7) {
                BlockPos pos = BlockPos.containing(origin.add(dir.scale(along)).add(side.scale(s)));
                if (!level.isLoaded(pos) || seen.contains(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (state.isAir() || state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0
                        || !state.isCollisionShapeFullBlock(level, pos) || !level.mayInteract(p, pos)) continue;
                seen.add(pos);
                level.destroyBlock(pos, false);
                Network.toDimension(new Network.Event(Network.Type.DEBRIS, Block.getId(state),
                        Vec3.atLowerCornerOf(pos), dir, normal, 0, 0), level.dimension());
            }
    }
}
