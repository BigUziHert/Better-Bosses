package survival.balance.clienttest;

import com.google.gson.GsonBuilder;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** TEST ONLY. Exercises the actual transformed client camera entry points in a
 * running Minecraft client. This is API-state evidence, not rendered footage. */
@EventBusSubscriber(modid = "bossfight_clientpilot", value = Dist.CLIENT)
public final class BossesRiseCameraSmoke {
    private static boolean finished;
    private static int ticks;

    private BossesRiseCameraSmoke() {}

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("survival.bossBalance.bossesRiseCameraSmoke") || finished || ++ticks < 10) return;
        finished = true;
        Minecraft client = Minecraft.getInstance();
        List<Map<String, Object>> checks = new ArrayList<>();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("startedAt", Instant.now().toString());
        result.put("scope", "Actual client runtime: all seven cinematic handler enum values through both overloads; no rendered encounter claim");
        try {
            String root = "net.unusual.block_factorys_bosses.client.";
            Class<?> camera = Class.forName(root + "camera.BossesRiseClientCinematicCamera");
            Class<?> handlerType = Class.forName(root + "camera.CinematicCameraTypes");
            Class<?> trackedType = Class.forName(root + "CinematicEntity");
            int[] cameraBoneChanges = {0};
            Object tracked = Proxy.newProxyInstance(trackedType.getClassLoader(), new Class<?>[]{trackedType}, (proxy, method, args) -> {
                if (method.getName().equals("setCameraBone")) cameraBoneChanges[0]++;
                if (method.getName().equals("toString")) return "BossesRiseCameraSmokeFixture";
                if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName().equals("equals")) return proxy == args[0];
                return null;
            });
            boolean guiBefore = client.options.hideGui;
            Object perspectiveBefore = client.options.getCameraType();
            Object fovBefore = client.options.fov().get();
            camera.getMethod("stopCinematicCamera").invoke(null);
            for (Object handler : handlerType.getEnumConstants()) {
                for (String overload : List.of("enum", "string")) {
                    String label = handler.toString() + "/" + overload;
                    if (overload.equals("enum")) {
                        camera.getMethod("startCinematicCamera", handlerType, trackedType, String.class).invoke(null, handler, tracked, "camera");
                    } else {
                        camera.getMethod("startCinematicCamera", String.class, trackedType, String.class).invoke(null, handler.toString(), tracked, "camera");
                    }
                    check(checks, label + "/camera_inactive", Boolean.FALSE.equals(camera.getMethod("isCameraActive").invoke(null)));
                    check(checks, label + "/handler_inactive", Boolean.FALSE.equals(camera.getMethod("isHandlerActive", handlerType).invoke(null, handler)));
                    check(checks, label + "/no_tracked_target", camera.getMethod("getTrackedObject").invoke(null) == null);
                    check(checks, label + "/no_camera_bone_write", cameraBoneChanges[0] == 0);
                    check(checks, label + "/gui_unchanged", client.options.hideGui == guiBefore);
                    check(checks, label + "/perspective_unchanged", client.options.getCameraType() == perspectiveBefore);
                    check(checks, label + "/fov_unchanged", client.options.fov().get().equals(fovBefore));
                }
            }
        } catch (Throwable error) {
            checks.add(Map.of("name", "runtime_exception", "passed", false, "error", error.toString()));
        }
        result.put("checks", checks);
        result.put("passed", checks.stream().filter(row -> Boolean.TRUE.equals(row.get("passed"))).count());
        result.put("failed", checks.stream().filter(row -> !Boolean.TRUE.equals(row.get("passed"))).count());
        result.put("finishedAt", Instant.now().toString());
        try {
            Files.writeString(client.gameDirectory.toPath().resolve("bossesrise-camera-smoke.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
            System.getLogger("BossesRiseCameraSmoke").log(System.Logger.Level.INFO, "Bosses Rise camera smoke: " + result.get("passed") + " passed, " + result.get("failed") + " failed");
        } catch (Exception error) {
            throw new IllegalStateException("Cannot save isolated client camera smoke evidence", error);
        } finally {
            client.stop();
        }
    }

    private static void check(List<Map<String, Object>> checks, String name, boolean passed) {
        checks.add(Map.of("name", name, "passed", passed));
    }
}
