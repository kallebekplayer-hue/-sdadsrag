package dev.cortelab;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = CorteLab.ID)
public final class ServerEvents {
    private record Domain(ServerLevel level, Vec3 center, double radius, int until) {}

    private static final Map<UUID, Domain> DOMAINS = new HashMap<>();

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(CorteLab.ID)
                .requires(s -> s.hasPermission(2));
        root.then(Commands.literal("ragdoll").then(Commands.argument("targets", EntityArgument.entities())
                .executes(c -> {
                    int n = 0;
                    for (Entity e : EntityArgument.getEntities(c, "targets")) {
                        if (!(e instanceof LivingEntity)) continue;
                        Network.toDimension(Network.Event.of(Network.Type.CAPTURE, e.getId(), 0),
                                e.level().dimension());
                        if (!(e instanceof Player)) e.discard();
                        n++;
                    }
                    return n;
                })));
        root.then(Commands.literal("poder")
                .then(Commands.literal("fenda").executes(c -> {
                    Powers.rift(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("retalhar")
                        .executes(c -> shred(c.getSource(), 3))
                        .then(Commands.argument("intensidade", IntegerArgumentType.integer(1, 8))
                                .executes(c -> shred(c.getSource(), IntegerArgumentType.getInteger(c, "intensidade")))))
                .then(Commands.literal("horizonte")
                        .executes(c -> horizon(c.getSource(), 0))
                        .then(Commands.argument("inclinacao", DoubleArgumentType.doubleArg(-180, 180))
                                .executes(c -> horizon(c.getSource(),
                                        Math.toRadians(DoubleArgumentType.getDouble(c, "inclinacao")))))));
        root.then(Commands.literal("dominio")
                .then(Commands.literal("off").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    end(p.getUUID());
                    return 1;
                }))
                .then(Commands.argument("raio", DoubleArgumentType.doubleArg(4, 32)).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    end(p.getUUID());
                    double radius = DoubleArgumentType.getDouble(c, "raio");
                    Domain d = new Domain(p.serverLevel(), p.position(), radius,
                            p.server.getTickCount() + 20 * 30);
                    DOMAINS.put(p.getUUID(), d);
                    send(d, radius);
                    return 1;
                })));
        root.then(Commands.literal("explode").then(Commands.argument("strength", DoubleArgumentType.doubleArg(0, 30))
                .executes(c -> {
                    Vec3 p = c.getSource().getPosition();
                    Network.toDimension(new Network.Event(Network.Type.EXPLODE, 0, p, Vec3.ZERO, Vec3.ZERO,
                            DoubleArgumentType.getDouble(c, "strength"), 0), c.getSource().getLevel().dimension());
                    return 1;
                })));
        root.then(Commands.literal("clear").executes(c -> control(c.getSource(), Network.Type.CLEAR, 0)));
        root.then(Commands.literal("debug").executes(c -> control(c.getSource(), Network.Type.DEBUG, 0)));
        root.then(Commands.literal("gore").executes(c -> control(c.getSource(), Network.Type.GORE, 0)));
        root.then(Commands.literal("quality").then(Commands.argument("substeps", IntegerArgumentType.integer(4, 20))
                .executes(c -> control(c.getSource(), Network.Type.SUBSTEPS,
                        IntegerArgumentType.getInteger(c, "substeps")))));
        root.then(Commands.literal("gravity").then(Commands.argument("value", DoubleArgumentType.doubleArg(0, 60))
                .executes(c -> control(c.getSource(), Network.Type.GRAVITY,
                        DoubleArgumentType.getDouble(c, "value")))));
        event.getDispatcher().register(root);
    }

    private static int shred(CommandSourceStack s, int intensity) throws CommandSyntaxException {
        Powers.shred(s.getPlayerOrException(), intensity);
        return 1;
    }

    private static int horizon(CommandSourceStack s, double roll) throws CommandSyntaxException {
        Powers.horizon(s.getPlayerOrException(), roll);
        return 1;
    }

    private static int control(CommandSourceStack s, Network.Type type, double value) throws CommandSyntaxException {
        Network.toPlayer(Network.Event.of(type, 0, value), s.getPlayerOrException());
        return 1;
    }

    private static void send(Domain d, double radius) {
        Network.toDimension(new Network.Event(Network.Type.DOMAIN, 0, d.center, Vec3.ZERO, Vec3.ZERO, radius, 0),
                d.level.dimension());
    }

    private static void end(UUID owner) {
        Domain d = DOMAINS.remove(owner);
        if (d != null) send(d, 0);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent.Post event) {
        if (DOMAINS.isEmpty()) return;
        int now = event.getServer().getTickCount();
        for (UUID id : List.copyOf(DOMAINS.keySet())) {
            Domain d = DOMAINS.get(id);
            ServerPlayer owner = event.getServer().getPlayerList().getPlayer(id);
            if (owner == null || !owner.isAlive() || owner.serverLevel() != d.level || now > d.until) {
                end(id);
                continue;
            }
            if (now % 4 != 0) continue;
            var random = owner.getRandom();
            var targets = d.level.getEntitiesOfClass(LivingEntity.class,
                    new net.minecraft.world.phys.AABB(d.center, d.center).inflate(d.radius),
                    e -> e != owner && e.isAlive() && e.position().distanceTo(d.center) <= d.radius);
            // Alterna Fenda (em alvos) e cortes soltos pela área (atingem corpos).
            Vec3 point = !targets.isEmpty() && now % 8 == 0
                    ? targets.get(random.nextInt(targets.size())).getBoundingBox().getCenter()
                    : d.center.add((random.nextDouble() - 0.5) * d.radius * 1.4, random.nextDouble() * 2,
                            (random.nextDouble() - 0.5) * d.radius * 1.4);
            double a = random.nextDouble() * Math.PI * 2;
            Vec3 dir = new Vec3(Math.cos(a), 0, Math.sin(a));
            Powers.slash(owner, point.subtract(dir.scale(2)), dir,
                    Powers.tilted(dir, random.nextDouble() * Math.PI), 4, 3, 5);
        }
    }

    @SubscribeEvent
    public static void explosion(ExplosionEvent.Detonate event) {
        if (event.getLevel().isClientSide) return;
        Network.toDimension(new Network.Event(Network.Type.EXPLODE, 0, event.getExplosion().center(),
                Vec3.ZERO, Vec3.ZERO, 10, 0), event.getLevel().dimension());
    }
}
