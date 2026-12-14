package io.github.itsuki117.homeserver.server;

import io.github.itsuki117.homeserver.common.ApiClient;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static io.github.itsuki117.homeserver.HomeServerMod.LOG;

/**
 * 専用サーバーの起動から停止までを見て、状態報告と無人時の自動停止を行う。
 * イベントはすべてサーバースレッドで呼ばれる。
 */
public final class ServerLifecycle {
    private static final long WARN_BEFORE_MS = 60_000;
    private static final long FINAL_REPORT_WAIT_MS = 3_000;
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(5);

    private MinecraftServer server;
    private StatusReporter reporter;
    private IdleTracker idle;
    private boolean autoPoweroff;
    private Path flagPath;
    private int reportEveryTicks = 20 * 60;
    private int ticks;

    @SubscribeEvent
    public void onStarting(ServerStartingEvent event) {
        MinecraftServer s = event.getServer();
        if (!s.isDedicatedServer()) return;
        server = s;

        String baseUrl = ServerConfig.API_BASE_URL.get().trim();
        String token = ServerConfig.SERVER_TOKEN.get().trim();
        ApiClient api = null;
        if (baseUrl.isEmpty() || token.isEmpty()) {
            LOG.warn("[homeserver] apiBaseUrl or serverToken is empty in config/homeserver-server.toml; status reports are off");
        } else {
            try {
                api = new ApiClient(baseUrl, token, HTTP_TIMEOUT);
            } catch (IllegalArgumentException e) {
                LOG.error("[homeserver] apiBaseUrl is not a valid URL; status reports are off");
            }
        }
        reporter = new StatusReporter(api, LOG);
        reportEveryTicks = 20 * ServerConfig.REPORT_INTERVAL_SECONDS.get();

        int idleMinutes = ServerConfig.IDLE_SHUTDOWN_MINUTES.get();
        int graceMinutes = ServerConfig.BOOT_GRACE_MINUTES.get();
        idle = new IdleTracker(System.currentTimeMillis(), minutes(graceMinutes), minutes(idleMinutes), WARN_BEFORE_MS);
        autoPoweroff = ServerConfig.AUTO_POWEROFF.get();
        flagPath = resolveFlagPath(ServerConfig.POWEROFF_FLAG_PATH.get());
        deleteFlag(); // 前回の残りで電源を切らないように

        LOG.info("[homeserver] reports={} idleShutdown={} bootGrace={}min autoPoweroff={} flag={}",
                reporter.enabled() ? "on" : "off",
                idleMinutes > 0 ? idleMinutes + "min" : "off",
                graceMinutes, autoPoweroff, flagPath);
        reporter.report("starting", List.of(), s.getMaxPlayers());
    }

    @SubscribeEvent
    public void onStarted(ServerStartedEvent event) {
        if (server == null) return;
        reportRunning(null);
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (server == null) return;
        reportRunning(null);
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (server == null) return;
        // このイベントの時点では、抜けるプレイヤーがまだ一覧に残っている
        reportRunning(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || server == null) return;
        ticks++;
        if (ticks % 20 == 0) checkIdle();
        if (ticks % reportEveryTicks == 0) reportRunning(null);
    }

    @SubscribeEvent
    public void onStopping(ServerStoppingEvent event) {
        if (server == null) return;
        reporter.report("stopping", playerNames(null), server.getMaxPlayers());
    }

    @SubscribeEvent
    public void onStopped(ServerStoppedEvent event) {
        if (server == null) return;
        reporter.report("stopped", List.of(), null);
        reporter.close(FINAL_REPORT_WAIT_MS);
        server = null;
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        // /homeserver status（OP レベル 3 以上、またはサーバーのコンソール）
        event.getDispatcher().register(Commands.literal("homeserver")
                .requires(src -> src.hasPermission(3))
                .then(Commands.literal("status").executes(ctx -> {
                    String line = statusLine();
                    ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                    return 1;
                })));
    }

    private void checkIdle() {
        switch (idle.update(System.currentTimeMillis(), server.getPlayerCount())) {
            case WARN -> LOG.info("[homeserver] nobody online; the server will stop in 1 minute");
            case CANCEL -> LOG.info("[homeserver] a player joined; idle shutdown cancelled");
            case SHUTDOWN -> idleShutdown();
            default -> { }
        }
    }

    private void idleShutdown() {
        LOG.info("[homeserver] nobody online for {} min; stopping the server (autoPoweroff={})",
                ServerConfig.IDLE_SHUTDOWN_MINUTES.get(), autoPoweroff);
        if (autoPoweroff) {
            try {
                Path parent = flagPath.getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(flagPath, "idle shutdown at " + Instant.now() + "\n");
            } catch (IOException e) {
                LOG.error("[homeserver] could not write {}; the machine will stay on", flagPath, e);
            }
        }
        // /stop と同じ通常停止。ワールドを保存してから終了する
        server.halt(false);
    }

    private void reportRunning(UUID leaving) {
        reporter.report("running", playerNames(leaving), server.getMaxPlayers());
    }

    private List<String> playerNames(UUID exclude) {
        return server.getPlayerList().getPlayers().stream()
                .filter(p -> exclude == null || !p.getUUID().equals(exclude))
                .map(ServerPlayer::getGameProfile)
                .map(g -> g.getName())
                .toList();
    }

    private String statusLine() {
        if (server == null || idle == null) return "[homeserver] not active";
        long at = idle.shutdownAt();
        String idlePart;
        if (!idle.enabled()) idlePart = "idle shutdown off";
        else if (at < 0) idlePart = "players online";
        else idlePart = "idle stop in " + Math.max(0, (at - System.currentTimeMillis()) / 1000) + "s";
        return "[homeserver] players=" + server.getPlayerCount()
                + ", " + idlePart
                + ", reports=" + (reporter.enabled() ? "on" : "off")
                + ", autoPoweroff=" + autoPoweroff;
    }

    private void deleteFlag() {
        try {
            if (Files.deleteIfExists(flagPath)) LOG.info("[homeserver] removed stale {}", flagPath);
        } catch (IOException e) {
            LOG.warn("[homeserver] could not remove {}", flagPath, e);
        }
    }

    private static Path resolveFlagPath(String configured) {
        Path p = Path.of(configured.isBlank() ? "auto-poweroff.flag" : configured.trim());
        // 相対パスはサーバーの作業フォルダ（systemd の WorkingDirectory）から
        return p.isAbsolute() ? p : Path.of("").toAbsolutePath().resolve(p).normalize();
    }

    private static long minutes(int m) {
        return m * 60_000L;
    }
}
