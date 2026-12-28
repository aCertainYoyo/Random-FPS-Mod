package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void randomfps$onClientTick(CallbackInfo ci) {
        RandomFpsMod.handleClientTick((Minecraft) (Object) this);
    }
}
