package osaidii.eternalpotions.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import osaidii.eternalpotions.effect.EternalEffects;

import java.util.ArrayList;
import java.util.List;

/**
 * Preserves Eternal effects when milk is drunk.
 *
 * Milk has no dedicated class in 26.3 — it calls LivingEntity.removeAllEffects().
 * This mixin snapshots Eternal effects at HEAD and re-applies them at RETURN
 * so the effect is back on the entity within the same tick. The command
 * exception (/effect clear) uses EffectCommands which we detect via stack trace.
 */
@Mixin(LivingEntity.class)
public class MilkPreserveMixin {

    @Unique
    private List<MobEffectInstance> eternalPotions$savedOnRemove = null;

    private static List<Holder<MobEffect>> eternalEffects() {
        return List.of(
                EternalEffects.ETERNAL_SPEED,
                EternalEffects.ETERNAL_REGENERATION,
                EternalEffects.ETERNAL_RESISTANCE,
                EternalEffects.ETERNAL_STRENGTH
        );
    }

    @Inject(method = "removeAllEffects", at = @At("HEAD"))
    private void eternalPotions$snapshotEternalEffects(CallbackInfoReturnable<Boolean> cir) {
        if (eternalPotions$isClearCommandContext()) {
            this.eternalPotions$savedOnRemove = null;
            return;
        }

        LivingEntity self = (LivingEntity)(Object) this;
        if (self.level().isClientSide()) return;

        List<MobEffectInstance> saved = new ArrayList<>(4);
        for (Holder<MobEffect> effect : eternalEffects()) {
            MobEffectInstance inst = self.getEffect(effect);
            if (inst != null) {
                saved.add(new MobEffectInstance(inst));
            }
        }
        this.eternalPotions$savedOnRemove = saved;
    }

    @Inject(method = "removeAllEffects", at = @At("RETURN"))
    private void eternalPotions$restoreEternalEffects(CallbackInfoReturnable<Boolean> cir) {
        List<MobEffectInstance> saved = this.eternalPotions$savedOnRemove;
        this.eternalPotions$savedOnRemove = null;

        if (saved == null || saved.isEmpty()) return;

        LivingEntity self = (LivingEntity)(Object) this;
        for (MobEffectInstance inst : saved) {
            self.removeEffect(inst.getEffect());
            self.addEffect(inst);
        }
    }

    @Unique
    private static boolean eternalPotions$isClearCommandContext() {
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            if ("net.minecraft.server.commands.EffectCommands".equals(e.getClassName())) {
                return true;
            }
        }
        return false;
    }
}