package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;

@Mixin(Options.class)
public abstract class OptionsMixin {
    @Shadow
    @Final
    @Mutable
    public KeyMapping[] keyMappings;

    @Unique
    private boolean randomfps$registeredKeys;

    @Inject(method = "load", at = @At("HEAD"))
    private void randomfps$registerKeyMappingsBeforeLoad(CallbackInfo ci) {
        if (this.randomfps$registeredKeys) {
            return;
        }
        this.randomfps$registeredKeys = true;
        RandomFpsMod.ensureKeyMappingsCreated();

        int oldLen = this.keyMappings.length;
        KeyMapping[] extended = Arrays.copyOf(this.keyMappings, oldLen + 2);
        extended[oldLen] = RandomFpsMod.TOGGLE_CULLING_KEY;
        extended[oldLen + 1] = RandomFpsMod.TOGGLE_HUD_KEY;
        this.keyMappings = extended;
    }
}
