package dev.cortelab.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cortelab.CorteLab;
import dev.cortelab.physics.Vec;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = CorteLab.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class Controls {
    private static final KeyMapping GRAB = key("grab", GLFW.GLFW_KEY_G);
    private static final KeyMapping TEAR = key("tear", GLFW.GLFW_KEY_R);
    private static double holdDistance;

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key.cortelab." + name, InputConstants.Type.KEYSYM, code, "key.categories.cortelab");
    }

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(GRAB);
        event.register(TEAR);
    }

    static void tick(Minecraft mc) {
        var world = ClientRagdolls.WORLD;
        var e = mc.player.getEyePosition();
        var l = mc.player.getViewVector(1);
        Vec eye = new Vec(e.x, e.y, e.z), look = new Vec(l.x, l.y, l.z);
        if (GRAB.isDown() && mc.screen == null) {
            if (!world.grabbing()) {
                var aim = world.aim(eye, look, 4);
                if (aim != null) {
                    holdDistance = Math.max(1.8, aim.distance());
                    world.grab(eye, look, 4);
                }
            }
            world.drag(eye.add(look.mul(holdDistance)));
        } else world.release(); // o corpo mantém a velocidade: dá para arremessar
        while (TEAR.consumeClick()) world.tearGrabbed();
    }
}
