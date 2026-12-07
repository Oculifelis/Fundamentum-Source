package com.fundamentum.emissivetest.mixin;

import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Test runs only (-Pemissivetest): the sound engine never opens an audio device. */
@Mixin(SoundEngine.class)
public class NoAudioMixin {
    @Inject(method = "loadLibrary", at = @At("HEAD"), cancellable = true, remap = false)
    private void fundamentum$noAudio(CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "shouldChangeDevice", at = @At("HEAD"), cancellable = true, remap = false)
    private void fundamentum$noDeviceChange(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
