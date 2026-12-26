package dev.cortelab.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cortelab.CorteLab;
import dev.cortelab.physics.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = CorteLab.ID, value = Dist.CLIENT)
public final class RagdollRenderer {
    private static final ResourceLocation WHITE =
            ResourceLocation.fromNamespaceAndPath(CorteLab.ID, "textures/white.png");

    private record Placed(Face face, Vec[] points, int light) {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var world = ClientRagdolls.WORLD;
        Vec3 c = event.getCamera().getPosition();
        Vec camera = new Vec(c.x, c.y, c.z);
        float partial = event.getPartialTick();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType solid = RenderType.entityCutoutNoCull(WHITE);

        // Agrupa por material para desenhar cada textura uma única vez.
        Map<RenderType, List<Placed>> batches = new LinkedHashMap<>();
        for (Ragdoll r : world.ragdolls)
            for (Body b : r.bodies) {
                Vec pos = b.lastX.add(b.x.sub(b.lastX).mul(partial));
                Quat q = Quat.nlerp(b.lastQ, b.q, partial);
                int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(pos.x(), pos.y() + 0.1, pos.z()));
                for (Face f : b.faces) {
                    Vec[] p = new Vec[f.p().length];
                    for (int i = 0; i < p.length; i++) p[i] = pos.add(q.rotate(f.p()[i])).sub(camera);
                    RenderType type = f.material() instanceof RenderType t ? t : solid;
                    batches.computeIfAbsent(type, k -> new ArrayList<>()).add(new Placed(f, p, light));
                }
            }
        if (ClientRagdolls.domain != null) shrine(batches.computeIfAbsent(solid, k -> new ArrayList<>()), camera);

        batches.forEach((type, faces) -> {
            VertexConsumer out = buffers.getBuffer(type);
            for (Placed f : faces) polygon(out, f);
            buffers.endBatch(type);
        });

        if (!ClientRagdolls.STREAKS.isEmpty()) {
            VertexConsumer out = buffers.getBuffer(RenderType.lightning());
            for (var s : ClientRagdolls.STREAKS) {
                double age = s.age + partial;
                int alpha = (int) Math.max(0, 170 * (1 - age / 7));
                Vec head = s.origin.add(s.dir.mul(s.length * Math.min(1, age / 3))).sub(camera);
                Vec tail = s.origin.add(s.dir.mul(s.length * Math.max(0, (age - 3) / 4))).sub(camera);
                Vec half = s.side.mul(s.width / 2);
                Vec thick = s.side.cross(s.dir).normalized().mul(0.02);
                // Fio na frente de ataque e duas bordas finas no rastro.
                strip(out, head.sub(half), head.add(half), thick.mul(2), alpha);
                strip(out, tail.sub(half), head.sub(half), thick, alpha / 2);
                strip(out, tail.add(half), head.add(half), thick, alpha / 2);
            }
            buffers.endBatch(RenderType.lightning());
        }

        if (ClientRagdolls.debug) {
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            for (Ragdoll r : world.ragdolls) {
                for (Body b : r.bodies)
                    for (Face f : b.faces) {
                        if (!f.solid()) continue;
                        for (int i = 0; i < f.p().length; i++)
                            line(lines, b.toWorld(f.p()[i]).sub(camera),
                                    b.toWorld(f.p()[(i + 1) % f.p().length]).sub(camera), 0, 255, 80);
                    }
                for (Joint j : r.joints)
                    line(lines, j.a().x.sub(camera), j.a().toWorld(j.anchorA()).sub(camera), 255, 255, 0);
            }
            buffers.endBatch(RenderType.lines());
        }
    }

    /** Santuário original do domínio: anel de monólitos com veios vermelhos e um portal. */
    private static void shrine(List<Placed> out, Vec camera) {
        Vec center = ClientRagdolls.domain;
        double radius = ClientRagdolls.domainRadius;
        List<Face> faces = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6;
            Vec base = center.add(new Vec(Math.cos(a) * radius, 0, Math.sin(a) * radius));
            double h = i % 2 == 0 ? 2.5 : 1.5;
            faces.addAll(Face.box(base.add(new Vec(0, h, 0)), new Vec(0.35, h, 0.35), 0xFF141016, false));
            faces.addAll(Face.box(base.add(new Vec(0, h * 2 + 0.2, 0)), new Vec(0.5, 0.15, 0.5), 0xFFB0101C, false));
        }
        Vec gate = center.add(new Vec(0, 0, -radius * 0.6));
        for (int s = -1; s <= 1; s += 2)
            faces.addAll(Face.box(gate.add(new Vec(2 * s, 2.5, 0)), new Vec(0.3, 2.5, 0.3), 0xFF221418, false));
        faces.addAll(Face.box(gate.add(new Vec(0, 5.2, 0)), new Vec(3.2, 0.25, 0.45), 0xFF8E0F18, false));
        faces.addAll(Face.box(gate.add(new Vec(0, 4.4, 0)), new Vec(2.5, 0.12, 0.2), 0xFF141016, false));
        for (Face f : faces) {
            Vec[] p = new Vec[f.p().length];
            for (int i = 0; i < p.length; i++) p[i] = f.p()[i].sub(camera);
            out.add(new Placed(f, p, 0xF000F0));
        }
    }

    /** Leque de quads degenerados: aceita qualquer polígono convexo. */
    private static void polygon(VertexConsumer out, Placed pl) {
        Face f = pl.face;
        Vec[] p = pl.points;
        Vec n = p[1].sub(p[0]).cross(p[p.length - 1].sub(p[0])).normalized();
        for (int i = 1; i + 1 < p.length; i += 2) {
            int last = Math.min(i + 2, p.length - 1);
            for (int k : new int[]{0, i, i + 1, last})
                out.addVertex((float) p[k].x(), (float) p[k].y(), (float) p[k].z())
                        .setColor(f.argb() >> 16 & 255, f.argb() >> 8 & 255, f.argb() & 255, f.argb() >>> 24)
                        .setUv(f.u()[k], f.v()[k])
                        .setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(pl.light)
                        .setNormal((float) n.x(), (float) n.y(), (float) n.z());
        }
    }

    private static void strip(VertexConsumer out, Vec a, Vec b, Vec thick, int alpha) {
        for (Vec p : new Vec[]{a.sub(thick), b.sub(thick), b.add(thick), a.add(thick)})
            out.addVertex((float) p.x(), (float) p.y(), (float) p.z()).setColor(225, 215, 255, alpha);
    }

    private static void line(VertexConsumer out, Vec a, Vec b, int r, int g, int bl) {
        Vec n = b.sub(a).normalized();
        for (Vec p : new Vec[]{a, b})
            out.addVertex((float) p.x(), (float) p.y(), (float) p.z()).setColor(r, g, bl, 255)
                    .setNormal((float) n.x(), (float) n.y(), (float) n.z());
    }
}
