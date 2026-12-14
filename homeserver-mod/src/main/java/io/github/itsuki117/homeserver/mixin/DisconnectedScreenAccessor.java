package io.github.itsuki117.homeserver.mixin;

import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 接続失敗の画面から、失敗の理由と戻り先を読む */
@Mixin(DisconnectedScreen.class)
public interface DisconnectedScreenAccessor {
    @Accessor("reason")
    Component homeserver$getReason();

    @Accessor("parent")
    Screen homeserver$getParent();
}
