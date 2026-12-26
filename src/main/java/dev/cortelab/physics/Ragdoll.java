package dev.cortelab.physics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Corpos e articulações, montados a partir das caixas de qualquer modelo. */
public final class Ragdoll {
    public final List<Body> bodies = new ArrayList<>();
    public final List<Joint> joints = new ArrayList<>();
    int quietTicks;
    public int age;

    public boolean sleeping() { return quietTicks >= 40; }
    public void wake() { quietTicks = 0; }

    boolean joined(Body a, Body b) {
        for (Joint j : joints) if (j.connects(a, b)) return true;
        return false;
    }

    /** Cada cubo é uma lista de 6 faces em coordenadas do mundo. */
    public static Ragdoll fromCubes(List<List<Face>> cubes, Vec velocity) {
        List<Body> boxes = new ArrayList<>();
        for (List<Face> cube : cubes) {
            Body b = Body.of(cube, orientation(cube));
            if (b != null) boxes.add(b);
        }
        boxes.sort(Comparator.comparingDouble((Body b) -> -b.half.x() * b.half.y() * b.half.z()));

        // Camadas, olhos, orelhas e asas planas viram detalhe visual de um corpo maior.
        List<Body> main = new ArrayList<>();
        List<List<Face>> extra = new ArrayList<>();
        for (Body b : boxes) {
            int host = -1;
            for (int i = 0; i < main.size() && host < 0; i++)
                if (inside(main.get(i), b.x, 0.01)) host = i;
            boolean tiny = Math.min(b.half.x(), Math.min(b.half.y(), b.half.z())) <= 0.021
                    || b.half.x() * b.half.y() * b.half.z() < 0.0006 || main.size() >= 32;
            if (host < 0 && tiny && !main.isEmpty()) {
                host = 0;
                for (int i = 1; i < main.size(); i++)
                    if (gap(main.get(i), b.x) < gap(main.get(host), b.x)) host = i;
            }
            if (host < 0) {
                main.add(b);
                extra.add(new ArrayList<>());
            } else
                for (Face f : b.worldFaces()) extra.get(host).add(f.with(f.p(), false));
        }

        Ragdoll r = new Ragdoll();
        for (int i = 0; i < main.size(); i++) {
            Body b = main.get(i);
            List<Face> all = b.worldFaces();
            all.addAll(extra.get(i));
            Body full = Body.of(all, b.q);
            full.v = velocity;
            r.bodies.add(full);
        }

        // Árvore geradora: liga sempre a parte mais próxima das já conectadas.
        List<Body> done = new ArrayList<>(), left = new ArrayList<>(r.bodies);
        if (!left.isEmpty()) done.add(left.remove(0));
        while (!left.isEmpty()) {
            Body pa = null, pb = null;
            Vec anchor = null;
            double best = Double.MAX_VALUE;
            for (Body a : done)
                for (Body b : left) {
                    Vec p = b.x;
                    for (int i = 0; i < 4; i++) p = closest(b, closest(a, p));
                    Vec o = closest(a, p);
                    double d = o.sub(p).length() + a.x.sub(b.x).length() * 0.01;
                    if (d < best) { best = d; pa = a; pb = b; anchor = o.add(p).mul(0.5); }
                }
            r.joints.add(Joint.at(pa, pb, anchor, 1.2));
            left.remove(pb);
            done.add(pb);
        }
        return r;
    }

    private static Quat orientation(List<Face> cube) {
        Face big = cube.stream().max(Comparator.comparingDouble(Face::area)).orElseThrow();
        Vec x = big.p()[1].sub(big.p()[0]).normalized(), n = big.normal();
        Vec z = x.cross(n).normalized();
        return Quat.fromBasis(x, z.cross(x).normalized(), z);
    }

    private static Vec closest(Body b, Vec world) {
        Vec l = b.toLocal(world);
        return b.toWorld(new Vec(clamp(l.x(), b.half.x()), clamp(l.y(), b.half.y()), clamp(l.z(), b.half.z())));
    }
    private static double clamp(double v, double h) { return Math.max(-h, Math.min(h, v)); }
    private static double gap(Body b, Vec p) { return closest(b, p).sub(p).length(); }
    private static boolean inside(Body b, Vec p, double margin) { return gap(b, p) <= margin; }
}
