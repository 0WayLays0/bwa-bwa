package com.waylays.incursion.mixin;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No blocky clouds while an incursion's storm covers the sky (its own clouds are drawn instead). */
@Mixin(Options.class)
public abstract class OptionsCloudsMixin {
    @Inject(method = "getCloudsType", at = @At("HEAD"), cancellable = true)
    private void incursion$noCloudsInIncursion(CallbackInfoReturnable<CloudStatus> cir) {
        if (com.waylays.incursion.client.IncursionClient.hideClouds()) {
            cir.setReturnValue(CloudStatus.OFF);
        }
    }
}
