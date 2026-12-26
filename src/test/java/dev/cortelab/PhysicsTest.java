package dev.cortelab;

import dev.cortelab.physics.*;
import java.util.ArrayList;
import java.util.List;

/** Testes do motor sem Minecraft: ./gradlew physicsTest */
public final class PhysicsTest {
    static final Box FLOOR = new Box(new Vec(-50, -1, -50), new Vec(50, 0, 50));
    static int failures;

    static CollisionWorld world(Box... boxes) {
        return region -> java.util.Arrays.stream(boxes).filter(region::intersects).toList();
    }
    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "OK    " : "FALHA ") + name + " (" + detail + ")");
        if (!ok) failures++;
    }
    static List<Face> cube(double cx, double cy, double cz, double hx, double hy, double hz) {
        return Face.box(new Vec(cx / 16, cy / 16, cz / 16), new Vec(hx / 16, hy / 16, hz / 16), -1, true);
    }
    static List<List<Face>> humanoid(double up) {
        double y = up * 16;
        return List.of(cube(0, 18 + y, 0, 4, 6, 2), cube(0, 28 + y, 0, 4, 4, 4), cube(0, 28 + y, 0, 4.5, 4.5, 4.5),
                cube(-6, 18 + y, 0, 2, 6, 2), cube(6, 18 + y, 0, 2, 6, 2),
                cube(-2, 6 + y, 0, 2, 6, 2), cube(2, 6 + y, 0, 2, 6, 2));
    }
    static List<List<Face>> quadruped() {
        return List.of(cube(0, 12, 0, 6, 5, 8), cube(0, 16, 11, 4, 4, 3), cube(-4, 4, -6, 2, 4, 2),
                cube(4, 4, -6, 2, 4, 2), cube(-4, 4, 6, 2, 4, 2), cube(4, 4, 6, 2, 4, 2));
    }
    static void run(PhysicsWorld w, int ticks) {
        for (int i = 0; i < ticks; i++) w.tick(world(FLOOR), List.of());
    }
    static double volume(Ragdoll r) { return r.bodies.stream().mapToDouble(b -> b.volume).sum(); }
    static double lowest(Ragdoll r) {
        return r.bodies.stream().mapToDouble(Body::lowestPoint).min().orElseThrow();
    }
    static boolean finite(PhysicsWorld w) {
        return w.ragdolls.stream().flatMap(r -> r.bodies.stream())
                .allMatch(b -> Double.isFinite(b.x.length()) && b.x.length() < 100);
    }
    static PhysicsWorld with(List<List<Face>> cubes) {
        PhysicsWorld w = new PhysicsWorld();
        w.ragdolls.add(Ragdoll.fromCubes(cubes, Vec.ZERO));
        return w;
    }

    public static void main(String[] args) {
        for (var model : List.of(humanoid(0), quadruped(), humanoid(8))) {
            PhysicsWorld w = with(model);
            Ragdoll r = w.ragdolls.get(0);
            check("esqueleto é uma árvore", r.joints.size() == r.bodies.size() - 1, r.bodies.size() + " partes");
            run(w, 300);
            double error = r.joints.stream().mapToDouble(Joint::error).max().orElse(0);
            check("juntas unidas", error < 0.08, "erro " + error);
            check("acima do chão", lowest(r) > -0.08, "mínimo " + lowest(r));
        }

        Vec[][] planes = {{new Vec(0, 1.1, 0), new Vec(0, 1, 0)}, {new Vec(0.05, 1, 0), new Vec(1, 1, 0.3).normalized()},
                {new Vec(0.05, 1, 0), new Vec(1, 0, 0)}};
        for (Vec[] plane : planes) {
            PhysicsWorld w = with(humanoid(0));
            Ragdoll r = w.ragdolls.get(0);
            double before = volume(r);
            int parts = r.bodies.size(), cuts = 0;
            for (Body b : List.copyOf(r.bodies)) if (w.split(r, b, plane[0], plane[1])) cuts++;
            check("corte divide", cuts > 0 && r.bodies.size() == parts + cuts, cuts + " cortes");
            check("corte conserva volume", Math.abs(volume(r) - before) < before * 0.01, before + " -> " + volume(r));
            run(w, 200);
            check("pedaços estáveis", finite(w) && lowest(r) > -0.1, "mínimo " + lowest(r));
        }

        PhysicsWorld w = with(humanoid(0));
        Ragdoll r = w.ragdolls.get(0);
        for (int i = 0; i < 6; i++)
            w.slash(new Vec(0, 0.3 + i * 0.25, -3), new Vec(0, 0, 1), new Vec(0, 1, 0.1 * i).normalized(), 8, 3);
        run(w, 100);
        check("múltiplos cortes", r.bodies.size() > 10 && finite(w), r.bodies.size() + " pedaços");

        w = with(humanoid(0));
        r = w.ragdolls.get(0);
        int joints = r.joints.size();
        boolean grabbed = w.grab(new Vec(0, 1.1, 3), new Vec(0, 0, -1), 5);
        for (int i = 0; i < 40; i++) { w.drag(new Vec(0, 3, 0)); run(w, 1); }
        check("agarrar levanta o corpo", grabbed && r.bodies.stream().anyMatch(b -> b.x.y() > 2.2), "ok");
        check("arrancar membro", w.tearGrabbed() && r.joints.size() == joints - 1, "juntas " + r.joints.size());
        w.release();
        w.explode(r.bodies.get(0).x, 8, 12);
        run(w, 60);
        check("explosão desmembra", r.joints.size() < joints - 1 && finite(w), "juntas " + r.joints.size());

        PhysicsWorld many = new PhysicsWorld();
        for (int i = 0; i < 16; i++) many.ragdolls.add(Ragdoll.fromCubes(humanoid(i / 4 * 2.2 + 0.5), Vec.ZERO));
        run(many, 20);
        long t0 = System.nanoTime();
        run(many, 100);
        System.out.printf("Custo médio com 16 ragdolls: %.2f ms/tick%n", (System.nanoTime() - t0) / 1e8);
        check("muitos ragdolls estáveis", finite(many), "sem NaN");

        if (failures > 0) throw new AssertionError(failures + " falha(s)");
    }
}
