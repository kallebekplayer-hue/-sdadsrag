package dev.cortelab;

import dev.cortelab.client.ClientRagdolls;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.SimpleChannel;

/** O servidor envia apenas eventos; cada cliente simula. Nenhuma geometria trafega. */
public final class Network {
    private static final SimpleChannel CHANNEL = ChannelBuilder
            .named(ResourceLocation.fromNamespaceAndPath(CorteLab.ID, "main"))
            .networkProtocolVersion(2)
            .simpleChannel();

    /**
     * CAPTURE: id = entidade. SLASH: a=origem, b=direção, c=normal, value=alcance, width=largura.
     * EXPLODE: a=centro, value=força. DEBRIS: a=canto do bloco, b=direção, c=normal, id=estado.
     * DOMAIN: a=centro, value=raio (0 encerra). Os demais usam só value.
     */
    public enum Type { CAPTURE, SLASH, EXPLODE, DEBRIS, DOMAIN, CLEAR, DEBUG, GORE, SUBSTEPS, GRAVITY }

    public record Event(Type type, int id, Vec3 a, Vec3 b, Vec3 c, double value, double width) {
        public static Event of(Type type, int id, double value) {
            return new Event(type, id, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, value, 0);
        }
        static final StreamCodec<RegistryFriendlyByteBuf, Event> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeEnum(m.type);
            buf.writeVarInt(m.id);
            for (Vec3 v : new Vec3[]{m.a, m.b, m.c}) {
                buf.writeDouble(v.x);
                buf.writeDouble(v.y);
                buf.writeDouble(v.z);
            }
            buf.writeDouble(m.value);
            buf.writeDouble(m.width);
        }, buf -> new Event(buf.readEnum(Type.class), buf.readVarInt(), vec(buf), vec(buf), vec(buf),
                buf.readDouble(), buf.readDouble()));

        private static Vec3 vec(RegistryFriendlyByteBuf buf) {
            return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        }
    }

    static void init() {
        CHANNEL.messageBuilder(Event.class, NetworkDirection.PLAY_TO_CLIENT).codec(Event.CODEC)
                .consumerMainThread((m, ctx) -> ClientRagdolls.handle(m)).add();
    }

    public static void toDimension(Event message, ResourceKey<Level> dimension) {
        CHANNEL.send(message, PacketDistributor.DIMENSION.with(dimension));
    }

    public static void toPlayer(Event message, ServerPlayer player) {
        CHANNEL.send(message, PacketDistributor.PLAYER.with(player));
    }
}
