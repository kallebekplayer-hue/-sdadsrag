package dev.cortelab.client;

import dev.cortelab.CorteLab;
import dev.cortelab.Network;
import dev.cortelab.physics.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.*;

@Mod.EventBusSubscriber(modid = CorteLab.ID, value = Dist.CLIENT)
public final class ClientRagdolls {
    private static final int MAX = 20, LIFETIME = 20 * 120;

    static final PhysicsWorld WORLD = new PhysicsWorld();
    static final List<Streak> STREAKS = new ArrayList<>();
    static boolean debug;
    static Vec domain;
    static double domainRadius;
    private static boolean gore = true;
    private static ClientLevel level;

    static final class Streak {
        final Vec origin, dir, side;
        final double length, width;
        int age;
        Streak(Vec origin, Vec dir, Vec normal, double length, double width) {
            this.origin = origin;
            this.dir = dir;
            this.side = dir.cross(normal).normalized();
            this.length = length;
            this.width = width;
        }
    }

    /** Estado de cada entidade observada; ragdoll != null significa que ela está oculta. */
    private static final class Track {
        double lastY, fallen;
        int landed;
        Ragdoll ragdoll;
        boolean dead;
    }
    private static final Map<Integer, Track> TRACKS = new HashMap<>();

    /** Cortes recentes, reaplicados em corpos que surgem logo depois (morte pelo golpe). */
    private record Recent(Network.Event event, long until) {}
    private static final List<Recent> RECENT = new ArrayList<>();
    private static final Map<Vec, Integer> DRIPS = new HashMap<>();
    private static long time;

    public static void handle(Network.Event m) {
        syncLevel();
        if (level == null) return;
        switch (m.type()) {
            case CAPTURE -> {
                if (level.getEntity(m.id()) instanceof LivingEntity e) {
                    Ragdoll r = create(e, vec(e.getDeltaMovement().scale(20)));
                    if (r != null) track(e).ragdoll = r;
                    if (r != null) track(e).dead = true;
                }
            }
            case SLASH -> {
                slash(m);
                RECENT.add(new Recent(m, time + 20));
            }
            case EXPLODE -> WORLD.explode(vec(m.a()), 8, m.value());
            case DEBRIS -> debris(m);
            case DOMAIN -> {
                domain = m.value() > 0 ? vec(m.a()) : null;
                domainRadius = m.value();
            }
            case CLEAR -> clear();
            case DEBUG -> debug = !debug;
            case GORE -> gore = !gore;
            case SUBSTEPS -> WORLD.substeps = (int) m.value();
            case GRAVITY -> {
                WORLD.gravity = m.value();
                WORLD.ragdolls.forEach(Ragdoll::wake);
            }
        }
    }

    private static Vec vec(Vec3 v) { return new Vec(v.x, v.y, v.z); }

    private static Track track(LivingEntity e) {
        return TRACKS.computeIfAbsent(e.getId(), id -> {
            Track t = new Track();
            t.lastY = e.getY();
            return t;
        });
    }

    private static void add(Ragdoll r) {
        while (WORLD.ragdolls.size() >= MAX) WORLD.ragdolls.remove(0);
        WORLD.ragdolls.add(r);
    }

    private static Ragdoll create(LivingEntity e, Vec velocity) {
        if (e.isInvisible() || e instanceof ArmorStand) return null;
        var cubes = ModelCapture.capture(e);
        if (cubes.isEmpty()) return null; // modelo sem cubos: a entidade continua normal
        Ragdoll r = Ragdoll.fromCubes(cubes, velocity);
        if (r.bodies.isEmpty()) return null;
        add(r);
        return r;
    }

    private static void slash(Network.Event m) {
        Vec origin = vec(m.a()), dir = vec(m.b()), normal = vec(m.c());
        WORLD.slash(origin, dir, normal, m.value(), m.width());
        STREAKS.add(new Streak(origin, dir, normal, m.value(), m.width()));
    }

    /** O bloco vira um cubo com a própria textura e é dividido pelo plano do corte. */
    private static void debris(Network.Event m) {
        TextureAtlasSprite sprite = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper()
                .getParticleIcon(Block.stateById(m.id()));
        RenderType type = RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS);
        Vec center = vec(m.a()).add(new Vec(0.5, 0.5, 0.5));
        List<Face> cube = new ArrayList<>();
        for (Face f : Face.box(center, new Vec(0.49, 0.49, 0.49), -1, true))
            cube.add(new Face(f.p(), new float[]{sprite.getU0(), sprite.getU1(), sprite.getU1(), sprite.getU0()},
                    new float[]{sprite.getV1(), sprite.getV1(), sprite.getV0(), sprite.getV0()}, type, -1, true));
        Ragdoll r = Ragdoll.fromCubes(List.of(cube), vec(m.b()).mul(3).add(new Vec(0, 2, 0)));
        add(r);
        int before = WORLD.wounds.size();
        for (Body body : List.copyOf(r.bodies)) WORLD.split(r, body, center, vec(m.c()));
        while (WORLD.wounds.size() > before) WORLD.wounds.remove(WORLD.wounds.size() - 1); // pedra não sangra
    }

    private static void clear() {
        WORLD.ragdolls.clear();
        WORLD.release();
        WORLD.wounds.clear();
        TRACKS.clear();
        STREAKS.clear();
        RECENT.clear();
        DRIPS.clear();
    }

    private static void syncLevel() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            clear();
            domain = null;
            level = now;
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        syncLevel();
        if (level == null || mc.player == null || mc.isPaused()) return;
        time++;
        watchEntities(mc);
        WORLD.ragdolls.removeIf(r -> r.age > LIFETIME);
        STREAKS.removeIf(s -> ++s.age > 6);
        RECENT.removeIf(r -> r.until < time);
        Controls.tick(mc);
        List<Box> pushers = new ArrayList<>();
        if (!mc.player.isSpectator() && !WORLD.grabbing()) pushers.add(box(mc.player.getBoundingBox()));
        WORLD.tick(ClientRagdolls::blocks, pushers);
        blood();
    }

    /** Mortes e quedas altas de qualquer mob, detectadas no próprio cliente. */
    private static void watchEntities(Minecraft mc) {
        Set<Integer> seen = new HashSet<>();
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity e)) continue;
            // Em primeira pessoa o próprio corpo fica de fora (a câmera estaria dentro dele).
            if (e == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
            seen.add(e.getId());
            Track t = track(e);
            double dy = e.getY() - t.lastY;
            t.lastY = e.getY();
            if (e.isDeadOrDying()) {
                if (t.dead) continue;
                if (t.ragdoll == null) {
                    t.ragdoll = create(e, new Vec(0, Math.max(-20, dy * 20), 0));
                    if (t.ragdoll != null)
                        for (Recent r : RECENT) WORLD.slash(vec(r.event.a()), vec(r.event.b()), vec(r.event.c()),
                                r.event.value(), r.event.width());
                }
                t.dead = true;
                continue;
            }
            if (t.dead) { // renasceu
                t.dead = false;
                t.ragdoll = null;
            }
            if (dy < -0.35 && !e.onGround()) t.fallen -= dy;
            else if (dy > -0.05) t.fallen = 0;
            if (t.ragdoll == null && t.fallen > 4)
                t.ragdoll = create(e, new Vec(e.getDeltaMovement().x * 20, dy * 20, e.getDeltaMovement().z * 20));
            else if (t.ragdoll != null) {
                // Sobreviveu: levanta 2 s depois de parar.
                t.landed = dy > -0.05 ? t.landed + 1 : 0;
                if (t.landed > 40 || !WORLD.ragdolls.contains(t.ragdoll)) {
                    WORLD.ragdolls.remove(t.ragdoll);
                    t.ragdoll = null;
                    t.landed = 0;
                }
            }
        }
        TRACKS.keySet().retainAll(seen);
    }

    private static void blood() {
        if (gore) for (Vec w : WORLD.wounds) if (DRIPS.size() < 40) DRIPS.put(w, 12);
        WORLD.wounds.clear();
        var red = new DustParticleOptions(new Vector3f(0.45f, 0, 0.02f), 1.3f);
        var random = level.random;
        DRIPS.entrySet().removeIf(d -> {
            for (int i = 0; i < d.getValue() / 2; i++)
                level.addParticle(red, d.getKey().x() + random.nextGaussian() * 0.12,
                        d.getKey().y() + random.nextGaussian() * 0.12, d.getKey().z() + random.nextGaussian() * 0.12,
                        0, 0, 0);
            d.setValue(d.getValue() - 1);
            return d.getValue() <= 0;
        });
    }

    @SubscribeEvent
    public static void hide(RenderLivingEvent.Pre<?, ?> event) {
        if (ModelCapture.capturing) return;
        Track t = TRACKS.get(event.getEntity().getId());
        if (t != null && t.ragdoll != null) event.setCanceled(true);
    }

    /** Mão/outros: empurra. Espada: corta (agachado = vertical). Machado: arranca a junta. */
    @SubscribeEvent
    public static void attack(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || mc.player == null) return;
        Vec eye = vec(mc.player.getEyePosition()), look = vec(mc.player.getViewVector(1));
        PhysicsWorld.Aim aim = WORLD.aim(eye, look, 4);
        if (aim == null) return;
        // Não atravessa paredes: compara com o bloco mirado.
        if (mc.hitResult != null && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && vec(mc.hitResult.getLocation()).sub(eye).length() + 0.3 < aim.distance()) return;
        var item = mc.player.getMainHandItem().getItem();
        if (item instanceof SwordItem) {
            Vec side = look.cross(new Vec(0, 1, 0)).normalized();
            Vec normal = mc.player.isShiftKeyDown() ? side : side.cross(look).normalized();
            WORLD.split(aim.ragdoll(), aim.body(), aim.point(), normal);
        } else if (item instanceof AxeItem) {
            WORLD.severAt(aim.ragdoll(), aim.point(), 1.5);
        }
        WORLD.hit(eye, look, 4.5, item instanceof AxeItem ? 30 : 12);
        event.setCanceled(true);
        mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
    }

    private static Box box(AABB a) {
        return new Box(new Vec(a.minX, a.minY, a.minZ), new Vec(a.maxX, a.maxY, a.maxZ));
    }

    /** Colisão real dos blocos (lajes, escadas etc.). Chunk não carregado conta como sólido. */
    private static List<Box> blocks(Box region) {
        List<Box> out = new ArrayList<>();
        if (!level.hasChunkAt(BlockPos.containing(region.min().x(), region.min().y(), region.min().z()))) {
            out.add(region);
            return out;
        }
        AABB area = new AABB(region.min().x(), region.min().y(), region.min().z(),
                region.max().x(), region.max().y(), region.max().z());
        BlockPos.betweenClosedStream(Mth.floor(area.minX), Mth.floor(area.minY) - 1, Mth.floor(area.minZ),
                        Mth.floor(area.maxX), Mth.floor(area.maxY), Mth.floor(area.maxZ))
                .forEach(pos -> {
                    VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
                    for (AABB a : shape.toAabbs()) {
                        AABB moved = a.move(pos);
                        if (moved.intersects(area)) out.add(box(moved));
                    }
                });
        return out;
    }
}
