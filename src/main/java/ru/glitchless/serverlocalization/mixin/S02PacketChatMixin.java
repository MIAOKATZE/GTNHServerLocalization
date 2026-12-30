package ru.glitchless.serverlocalization.mixin;

import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.util.IChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.glitchless.serverlocalization.ServerLocalization;
import ru.glitchless.serverlocalization.chat.ChatTranslationResolver;
import ru.glitchless.serverlocalization.config.ServerLocalizationConfig;

/** Both outgoing chat constructors pass here. Missing translations remain available to the client. */
@Mixin(S02PacketChat.class)
public abstract class S02PacketChatMixin {

    @Shadow
    private IChatComponent field_148919_a;

    @Inject(method = "<init>(Lnet/minecraft/util/IChatComponent;Z)V", at = @At("RETURN"))
    private void serverlocalization$resolveTranslation(IChatComponent component, boolean chat, CallbackInfo ci) {
        try {
            if (!ServerLocalizationConfig.resolveChatTranslations) {
                return;
            }
            IChatComponent resolved = ChatTranslationResolver.resolve(this.field_148919_a);
            if (resolved != null) {
                this.field_148919_a = resolved;
            }
        } catch (Throwable t) {
            if (ServerLocalization.logger != null) {
                ServerLocalization.logger.error("Failed to resolve ChatComponentTranslation in S02PacketChat", t);
            }
        }
    }
}
