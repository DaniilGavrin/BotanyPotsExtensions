package ru.bytewizard.botanypotsextensions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.darkhax.bookshelf.common.api.util.IGameplayHelper;
import net.darkhax.bookshelf.common.api.util.TickAccumulator;
import net.darkhax.botanypots.common.api.context.BotanyPotContext;
import net.darkhax.botanypots.common.api.data.recipes.crop.Crop;
import net.darkhax.botanypots.common.impl.block.entity.BotanyPotBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.bytewizard.botanypotsextensions.GrowthScheduler;
import ru.bytewizard.botanypotsextensions.Metrics;
import java.util.function.Consumer;

@Mixin(value = BotanyPotBlockEntity.class, remap = false)
public abstract class PotMixin {
    @Shadow protected TickAccumulator growCooldown;
    @Shadow protected TickAccumulator exportCooldown;
    @Unique private GrowthScheduler bpe$plan;
    @Unique private long bpe$start;

    @Inject(method = {"reset", "onToolChanged", "loadAdditional"}, at = @At("HEAD"))
    private void bpe$invalidate(CallbackInfo ci) {
        if (bpe$plan != null) bpe$plan.dirty();
    }

    @Inject(method = "tickPot", at = @At("HEAD"), cancellable = true)
    private static void bpe$begin(Level level, BlockPos pos, BlockState state,
                                  BotanyPotBlockEntity pot, CallbackInfo ci) {
        if (!(level instanceof ServerLevel server)) return;
        PotMixin self = (PotMixin)(Object)pot;
        self.bpe$start = Metrics.start();
        if (self.bpe$plan == null) self.bpe$plan = new GrowthScheduler();
        if (self.growCooldown.getTicks() <= 0 && self.exportCooldown.getTicks() == 0
                && self.bpe$plan.advance(server, pot)) {
            Metrics.tick(self.bpe$start, true);
            ci.cancel();
        }
    }

    @Inject(method = "tickPot", at = @At("RETURN"))
    private static void bpe$finish(Level level, BlockPos pos, BlockState state,
                                   BotanyPotBlockEntity pot, CallbackInfo ci) {
        if (!(level instanceof ServerLevel)) return;
        PotMixin self = (PotMixin)(Object)pot;
        if (self.bpe$plan != null && GrowthScheduler.mode != ru.bytewizard.botanypotsextensions.Config.Mode.ORIGINAL)
            self.bpe$plan.checkOutput(pot);
        Metrics.tick(self.bpe$start, false);
    }

    @WrapOperation(method = "tickPot", at = @At(value = "INVOKE",
        target = "Lnet/darkhax/botanypots/common/api/data/recipes/crop/Crop;onHarvest(Lnet/darkhax/botanypots/common/api/context/BotanyPotContext;Lnet/minecraft/world/level/Level;Ljava/util/function/Consumer;)V"))
    private static void bpe$loot(Crop crop, BotanyPotContext ctx, Level level,
                                 Consumer<ItemStack> sink, Operation<Void> original) {
        long start = Metrics.start();
        original.call(crop, ctx, level, sink);
        Metrics.loot(start);
    }

    @WrapOperation(method = "tickPot", at = @At(value = "INVOKE",
        target = "Lnet/darkhax/bookshelf/common/api/util/IGameplayHelper;inventoryInsert(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack bpe$insert(IGameplayHelper helper, ServerLevel level, BlockPos pos,
                                        Direction side, ItemStack stack, Operation<ItemStack> original) {
        long start = Metrics.start();
        int before = stack.getCount();
        ItemStack rest = original.call(helper, level, pos, side, stack);
        Metrics.export(start, before - rest.getCount());
        return rest;
    }

    @Inject(method = "updateComparatorLevel", at = @At("HEAD"))
    private void bpe$signal(int value, CallbackInfo ci) {
        BotanyPotBlockEntity pot = (BotanyPotBlockEntity)(Object)this;
        if (pot.getLevel() instanceof ServerLevel && value != pot.comparatorLevel) Metrics.signals++;
    }
}
