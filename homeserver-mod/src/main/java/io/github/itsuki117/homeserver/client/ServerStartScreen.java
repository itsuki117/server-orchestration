package io.github.itsuki117.homeserver.client;

import io.github.itsuki117.homeserver.common.ApiClient;
import io.github.itsuki117.homeserver.common.ApiStatus;
import io.github.itsuki117.homeserver.common.ReportJson;
import io.github.itsuki117.homeserver.common.WaitPhase;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static io.github.itsuki117.homeserver.HomeServerMod.LOG;

/**
 * 接続に失敗したときに出す「サーバーを起動しています」の画面。
 * <ul>
 *   <li>開いたときに起動を依頼し（{@code POST /v1/start}）、5 秒ごとに {@code GET /v1/status} で段階を出す</li>
 *   <li>5 秒ごとにサーバーへ本物の ping（サーバー一覧と同じもの）を送り、通ったら「参加する」を押せるようにする</li>
 *   <li>前回の停止処理中だった場合は、止まったのを見て依頼し直す</li>
 * </ul>
 */
public final class ServerStartScreen extends Screen {
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);
    private static final long POLL_MS = 5_000;
    private static final long PING_MS = 5_000;
    private static final long RESTART_REQUEST_MIN_MS = 30_000;
    private static final int TEXT_WIDTH = 300;
    private static final String[] SPINNER = {"O o o", "o O o", "o o O", "o O o"};

    /** ping の接続は止まることがあるので、描画スレッドとは別の 1 本で行う */
    private static final ExecutorService PING_THREAD = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "homeserver-ping");
        t.setDaemon(true);
        return t;
    });

    private final Screen parent;
    private final ConnectTracker.Target target;
    private final Component originalReason;
    private final ApiClient api; // URL がおかしければ null
    private final ServerStatusPinger pinger = new ServerStatusPinger();
    private final ServerData pingData;
    private final AtomicBoolean pingInFlight = new AtomicBoolean();
    private final long openedAt = System.currentTimeMillis();

    private boolean initialized;
    private long lastPollAt;
    private long lastPingAt;
    private long lastStartRequestAt;
    private volatile ApiStatus status;
    private volatile boolean apiFailing;
    private volatile boolean unauthorized;
    private boolean ready;
    private Button joinButton;

    public ServerStartScreen(Screen parent, ConnectTracker.Target target, Component originalReason, String baseUrl, String secret) {
        super(Component.translatable("homeserver.wait.title"));
        this.parent = parent;
        this.target = target;
        this.originalReason = originalReason;
        ApiClient a = null;
        try {
            a = new ApiClient(baseUrl, secret, HTTP_TIMEOUT);
        } catch (IllegalArgumentException e) {
            LOG.warn("[homeserver] apiBaseUrl in config/homeserver-client.toml is not a valid URL");
            apiFailing = true;
        }
        this.api = a;
        this.pingData = new ServerData(target.name(), target.address(), false);
        this.pingData.ping = -2;
    }

    @Override
    protected void init() {
        if (!initialized) {
            initialized = true;
            LOG.info("[homeserver] join failed ({}); waiting for the home server to start", originalReason.getString());
            requestStart();
            lastPingAt = System.currentTimeMillis(); // 直前に失敗したばかりなので、最初の ping は少し後で
        }
        int y = Math.min(height - 54, height / 2 + 40);
        joinButton = addRenderableWidget(Button.builder(Component.translatable("homeserver.wait.join"), b -> join())
                .bounds(width / 2 - 100, y, 200, 20)
                .build());
        joinButton.active = ready;
        addRenderableWidget(Button.builder(Component.translatable("homeserver.wait.back"), b -> onClose())
                .bounds(width / 2 - 100, y + 24, 200, 20)
                .build());
    }

    // ---- API ----

    private void requestStart() {
        if (api == null) return;
        lastStartRequestAt = System.currentTimeMillis();
        String player = Minecraft.getInstance().getUser().getName();
        api.postJsonAsync("/v1/start", ReportJson.startBody(player)).whenComplete((r, e) -> {
            if (e != null) {
                LOG.warn("[homeserver] start request failed: {}", e.toString());
                apiFailing = true;
                return;
            }
            LOG.info("[homeserver] start request -> HTTP {}", r.status());
            handleApiResponse(r);
        });
    }

    private void pollStatus() {
        if (api == null) return;
        api.getAsync("/v1/status").whenComplete((r, e) -> {
            if (e != null) {
                apiFailing = true;
                return;
            }
            handleApiResponse(r);
        });
    }

    private void handleApiResponse(ApiClient.Response r) {
        if (r.status() == 401) {
            unauthorized = true;
            apiFailing = false;
            return;
        }
        ApiStatus s = (r.status() / 100 == 2 || r.status() == 409) ? ApiStatus.parse(r.body()) : null;
        if (s == null) {
            apiFailing = true;
            return;
        }
        unauthorized = false;
        apiFailing = false;
        status = s;
    }

    // ---- ping ----

    private void pingServer() {
        if (!pingInFlight.compareAndSet(false, true)) return;
        pingData.ping = -2;
        PING_THREAD.execute(() -> {
            try {
                pinger.pingServer(pingData, () -> { });
            } catch (Exception e) {
                // まだ起動していない。次の回でまた試す
            } finally {
                pingInFlight.set(false);
            }
        });
    }

    @Override
    public void tick() {
        pinger.tick();
        long now = System.currentTimeMillis();
        if (!ready && pingData.ping >= 0) {
            ready = true;
            if (joinButton != null) joinButton.active = true;
            LOG.info("[homeserver] the home server answers a ping; ready to join");
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0F));
        }
        if (ready) return;
        if (now - lastPollAt >= POLL_MS) {
            lastPollAt = now;
            pollStatus();
            if (WaitPhase.shouldRequestStart(status) && now - lastStartRequestAt >= RESTART_REQUEST_MIN_MS) {
                requestStart();
            }
        }
        if (now - lastPingAt >= PING_MS) {
            lastPingAt = now;
            pingServer();
        }
    }

    private void join() {
        if (minecraft == null) return;
        ServerData data = target.data() != null ? target.data() : pingData;
        ConnectScreen.startConnecting(parent, minecraft, ServerAddress.parseString(data.ip), data, false);
    }

    // ---- 描画 ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        WaitPhase phase = WaitPhase.decide(status, ready);
        int x = width / 2;
        int y = Math.max(16, height / 2 - 70);

        Component title = switch (phase) {
            case READY -> Component.translatable("homeserver.wait.title_ready");
            case FAILED -> Component.translatable("homeserver.wait.title_failed");
            default -> this.title;
        };
        g.drawCenteredString(font, title, x, y, 0xFFFFFF);
        y += 16;

        if (phase != WaitPhase.READY && phase != WaitPhase.FAILED) {
            String frame = SPINNER[(int) ((System.currentTimeMillis() / 300) % SPINNER.length)];
            g.drawCenteredString(font, frame, x, y, 0x808080);
        }
        y += 14;

        Component message = switch (phase) {
            case REQUESTING -> Component.translatable("homeserver.wait.requesting");
            case REQUESTED -> Component.translatable("homeserver.wait.requested");
            case WAKING -> Component.translatable("homeserver.wait.waking");
            case STARTING -> Component.translatable("homeserver.wait.starting");
            case ALMOST -> Component.translatable("homeserver.wait.almost");
            case STOPPING -> Component.translatable("homeserver.wait.stopping");
            case READY -> Component.translatable("homeserver.wait.ready");
            case FAILED -> Component.translatable("homeserver.wait.failed", String.valueOf(status.lastError()));
        };
        y = drawWrapped(g, message, x, y, 0xFFFFFF) + 4;

        if (phase != WaitPhase.READY) {
            long sec = (System.currentTimeMillis() - openedAt) / 1000;
            Component elapsed = Component.translatable("homeserver.wait.elapsed", String.format("%d:%02d", sec / 60, sec % 60));
            g.drawCenteredString(font, elapsed, x, y, 0xA0A0A0);
            y += 14;
        }

        Component warning = null;
        if (unauthorized) warning = Component.translatable("homeserver.wait.warn_unauthorized");
        else if (apiFailing && phase != WaitPhase.READY) warning = Component.translatable("homeserver.wait.warn_api");
        else if (WaitPhase.deviceOffline(status) && phase != WaitPhase.READY) warning = Component.translatable("homeserver.wait.warn_device_offline");
        if (warning != null) drawWrapped(g, warning.copy().withStyle(ChatFormatting.YELLOW), x, y, 0xFFFF55);

        super.render(g, mouseX, mouseY, partialTick);
    }

    private int drawWrapped(GuiGraphics g, Component text, int x, int y, int color) {
        MultiLineLabel label = MultiLineLabel.create(font, text, TEXT_WIDTH);
        label.renderCentered(g, x, y, 9, color);
        return y + label.getLineCount() * 9;
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        pinger.removeAll();
    }
}
