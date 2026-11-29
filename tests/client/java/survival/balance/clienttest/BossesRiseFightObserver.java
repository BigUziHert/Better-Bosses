package survival.balance.clienttest;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** TEST ONLY. Observes the real connected client's synchronized entities and
 * camera, and saves the actual game framebuffer with Minecraft's screenshot API.
 * This class never starts/stops a cinematic or writes boss state. */
@EventBusSubscriber(modid = "bossfight_clientpilot", value = Dist.CLIENT)
public final class BossesRiseFightObserver {
    private static final Gson JSON = new Gson();
    private static long ticks, lastCapture;
    private static String previousSignature = "", pendingCapture;
    private static boolean previousCameraActive;
    private static Path log;
    private static double renderedFov;
    private static double configuredWorldFov;

    private BossesRiseFightObserver() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("survival.bossBalance.clientPlaytest")) return;
        Minecraft mc = Minecraft.getInstance();
        if (log == null) log = mc.gameDirectory.toPath().resolve("bossesrise-client-observations.jsonl");
        ++ticks;
        if (mc.player == null || mc.level == null || mc.getCurrentServer() == null
                || !mc.getCurrentServer().ip.equals("127.0.0.1:25576")) return;
        List<Map<String, Object>> bosses = new ArrayList<>();
        StringBuilder signature = new StringBuilder();
        for (Entity entity : mc.level.entitiesForRendering()) {
            String id = id(entity);
            if (!(entity instanceof LivingEntity boss) || !BossFightClientPilot.isRiseBoss(id)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id); row.put("uuid", boss.getUUID().toString());
            row.put("health", boss.getHealth()); row.put("maxHealth", boss.getMaxHealth());
            row.put("alive", boss.isAlive()); row.put("position", List.of(boss.getX(), boss.getY(), boss.getZ()));
            Object phase = invoke(boss, "getBossPhase");
            Object enraged = synchronizedValue(boss, "DATA_IS_ENRAGED");
            row.put("phase", phase); row.put("enraged", enraged);
            row.put("cinematic", invoke(boss, "isCinematic"));
            row.put("blackScreen", invoke(boss, "getCinematicBlackScreen"));
            row.put("immuneStacks", invoke(boss, "getImmuneStacks"));
            Object state = invoke(boss, "getState");
            if (state.equals("unavailable")) state = invoke(invoke(boss, "getStateController"), "getState");
            row.put("state", state == null ? "null" : state.toString());
            bosses.add(row);
            signature.append(id).append('/').append(boss.getUUID()).append('/').append(phase)
                    .append('/').append(enraged).append('/').append(boss.isAlive()).append(';');
        }
        Map<String, Object> camera = camera(mc);
        boolean active = Boolean.TRUE.equals(camera.get("cinematicActive"));
        String current = signature.toString();
        if (!current.equals(previousSignature)) {
            queueCapture(bosses.isEmpty() ? "boss_removed" : previousSignature.isEmpty() ? "activation" : "phase_change");
            record("boss_phase_observed", Map.of("bosses", bosses, "camera", camera));
            previousSignature = current;
        }
        if (active != previousCameraActive) {
            queueCapture(active ? "cinematic_activated" : "cinematic_deactivated");
            record("cinematic_state_changed", Map.of("bosses", bosses, "camera", camera));
            previousCameraActive = active;
        }
        if (!bosses.isEmpty() && ticks - lastCapture >= 400) queueCapture("periodic");
        if (ticks % 20 == 0) {
            Map<String, Object> sample = new LinkedHashMap<>();
            sample.put("bosses", bosses); sample.put("camera", camera);
            sample.put("player", mc.player.getGameProfile().getName());
            sample.put("playerHealth", mc.player.getHealth()); sample.put("playerMaxHealth", mc.player.getMaxHealth());
            sample.put("playerPosition", List.of(mc.player.getX(), mc.player.getY(), mc.player.getZ()));
            sample.put("screen", mc.screen == null ? "" : mc.screen.getClass().getName());
            sample.put("windowActive", mc.isWindowActive());
            sample.put("pauseOnLostFocus", mc.options.pauseOnLostFocus);
            record("client_sample", sample);
        }
    }

    @SubscribeEvent
    public static void rendered(RenderFrameEvent.Post event) {
        if (pendingCapture == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        String reason = pendingCapture; pendingCapture = null; lastCapture = ticks;
        String filename = "bossesrise-" + System.currentTimeMillis() + "-" + ticks + "-" + reason + ".png";
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("reason", reason); fields.put("file", mc.gameDirectory.toPath().resolve("screenshots").resolve(filename).toString());
        fields.put("camera", camera(mc));
        record("screenshot_requested", fields);
        Screenshot.grab(mc.gameDirectory, filename, mc.getMainRenderTarget(), result ->
                record("screenshot_result", Map.of("file", filename, "message", result.getString())));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fov(ViewportEvent.ComputeFov event) { renderedFov = event.getFOV(); if(event.usedConfiguredFov())configuredWorldFov=event.getFOV(); }

    private static void queueCapture(String reason) { if (pendingCapture == null || !reason.equals("periodic")) pendingCapture = reason; }

    private static Map<String, Object> camera(Minecraft mc) {
        Map<String, Object> row = new LinkedHashMap<>();
        Entity target = mc.getCameraEntity();
        row.put("target", target == null ? "" : id(target));
        row.put("targetUuid", target == null ? "" : target.getUUID().toString());
        row.put("targetIsPlayer", target == mc.player);
        row.put("guiHidden", mc.options.hideGui); row.put("fovSetting", mc.options.fov().get());
        row.put("renderedFov", renderedFov);
        row.put("configuredWorldFovCallback", configuredWorldFov);
        row.put("perspective", mc.options.getCameraType().toString());
        var renderCamera = mc.gameRenderer.getMainCamera();
        var pos = renderCamera.getPosition();
        row.put("renderCameraPosition", List.of(pos.x, pos.y, pos.z));
        row.put("renderCameraPitch", renderCamera.getXRot()); row.put("renderCameraYaw", renderCamera.getYRot());
        try {
            Class<?> manager = Class.forName("net.unusual.block_factorys_bosses.client.camera.BossesRiseClientCinematicCamera");
            row.put("cinematicActive", manager.getMethod("isCameraActive").invoke(null));
            Object tracked = manager.getMethod("getTrackedObject").invoke(null);
            row.put("cinematicTrackedTarget", tracked == null ? "" : tracked.toString());
            row.put("cinematicCameraBone", manager.getMethod("getCameraBone").invoke(null) == null ? "" : "present");
        } catch (ReflectiveOperationException error) { row.put("cinematicObservationError", error.toString()); }
        return row;
    }

    private static Object invoke(Object target, String method) {
        if (target == null) return "null";
        try { Object value = target.getClass().getMethod(method).invoke(target); return value == null ? "null" : value; }
        catch (ReflectiveOperationException unavailable) { return "unavailable"; }
    }

    private static Object synchronizedValue(Entity entity, String name) {
        try {
            var field = entity.getClass().getField(name);
            return entity.getEntityData().get((EntityDataAccessor<?>) field.get(null));
        } catch (ReflectiveOperationException unavailable) { return "unavailable"; }
    }

    private static synchronized void record(String event, Map<String, Object> data) {
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("utc", Instant.now().toString()); row.put("clientTick", ticks); row.put("event", event); row.putAll(data);
            Files.writeString(log, JSON.toJson(row) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception error) { System.getLogger("BossesRiseFightObserver").log(System.Logger.Level.WARNING, "Cannot record client evidence", error); }
    }

    private static String id(Entity entity) { return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(); }
}
