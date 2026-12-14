package io.github.itsuki117.homeserver.mixin;

import io.github.itsuki117.homeserver.client.ConnectTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 「接続」を押したとき（一覧・直接接続とも）に接続先を覚える。一覧の ping はここを通らない */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {
    @Inject(method = "startConnecting", at = @At("HEAD"))
    private static void homeserver$rememberTarget(Screen parent, Minecraft minecraft, ServerAddress address,
                                                  ServerData data, boolean quickPlay, CallbackInfo ci) {
        ConnectTracker.remember(address.getHost(), address.getPort(), data);
    }
}
