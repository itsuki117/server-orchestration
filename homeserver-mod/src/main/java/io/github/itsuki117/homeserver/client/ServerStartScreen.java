package io.github.itsuki117.homeserver.client;

import io.github.itsuki117.homeserver.common.ApiClient;
import io.github.itsuki117.homeserver.common.ReportJson;
import io.github.itsuki117.homeserver.common.StartOutcome;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.Duration;

import static io.github.itsuki117.homeserver.HomeServerMod.LOG;

/** 接続に失敗したときに出す画面。起動を依頼して、結果に合わせた案内を出す。 */
public final class ServerStartScreen extends Screen {
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);
    private static final int TEXT_WIDTH = 300;

    private final Screen parent;
    private final Component originalReason;
    private final String baseUrl;
    private final String secret;

    private boolean requested;
    private Component message = Component.translatable("homeserver.start.requesting");
    private Component detail = Component.empty();
    private MultiLineLabel messageLabel = MultiLineLabel.EMPTY;
    private MultiLineLabel detailLabel = MultiLineLabel.EMPTY;
    private MultiLineLabel reasonLabel = MultiLineLabel.EMPTY;

    public ServerStartScreen(Screen parent, Component originalReason, String baseUrl, String secret) {
        super(Component.translatable("homeserver.start.title"));
        this.parent = parent;
        this.originalReason = originalReason;
        this.baseUrl = baseUrl;
        this.secret = secret;
    }

    @Override
    protected void init() {
        if (!requested) {
            requested = true;
            sendRequest();
        }
        relayout();
        addRenderableWidget(Button.builder(Component.translatable("homeserver.start.back"), b -> onClose())
                .bounds(width / 2 - 100, Math.min(height - 30, height / 2 + 70), 200, 20)
                .build());
    }

    private void sendRequest() {
        ApiClient api;
        try {
            api = new ApiClient(baseUrl, secret, HTTP_TIMEOUT);
        } catch (IllegalArgumentException e) {
            LOG.warn("[homeserver] apiBaseUrl in config/homeserver-client.toml is not a valid URL");
            show(StartOutcome.unreachable());
            return;
        }
        String player = Minecraft.getInstance().getUser().getName();
        api.postJsonAsync("/v1/start", ReportJson.startBody(player)).whenComplete((r, e) -> {
            StartOutcome outcome;
            if (e != null) {
                LOG.warn("[homeserver] start request failed: {}", e.toString());
                outcome = StartOutcome.unreachable();
            } else {
                outcome = StartOutcome.from(r.status(), r.body());
                LOG.info("[homeserver] start request -> HTTP {} ({})", r.status(), outcome.kind());
            }
            Minecraft.getInstance().execute(() -> show(outcome));
        });
    }

    private void show(StartOutcome o) {
        message = switch (o.kind()) {
            case STARTING -> Component.translatable("homeserver.start.starting");
            case RUNNING -> Component.translatable("homeserver.start.running");
            case STOPPING -> Component.translatable("homeserver.start.stopping");
            case DEVICE_OFFLINE -> Component.translatable("homeserver.start.device_offline");
            case UNAUTHORIZED -> Component.translatable("homeserver.start.unauthorized");
            case API_ERROR -> o.httpStatus() > 0
                    ? Component.translatable("homeserver.start.api_error_status", o.httpStatus())
                    : Component.translatable("homeserver.start.api_error");
        };
        detail = o.lastError() != null
                ? Component.translatable("homeserver.start.last_error", o.lastError()).withStyle(ChatFormatting.YELLOW)
                : Component.empty();
        relayout();
    }

    private void relayout() {
        if (font == null) return;
        messageLabel = MultiLineLabel.create(font, message, TEXT_WIDTH);
        detailLabel = MultiLineLabel.create(font, detail, TEXT_WIDTH);
        reasonLabel = MultiLineLabel.create(font,
                Component.translatable("homeserver.start.original", originalReason).withStyle(ChatFormatting.GRAY), TEXT_WIDTH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        int x = width / 2;
        int y = Math.max(20, height / 2 - 70);
        g.drawCenteredString(font, title, x, y, 0xFFFFFF);
        y += 20;
        messageLabel.renderCentered(g, x, y);
        y += messageLabel.getLineCount() * 9 + 8;
        if (detailLabel.getLineCount() > 0) {
            detailLabel.renderCentered(g, x, y);
            y += detailLabel.getLineCount() * 9 + 8;
        }
        reasonLabel.renderCentered(g, x, y);
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }
}
