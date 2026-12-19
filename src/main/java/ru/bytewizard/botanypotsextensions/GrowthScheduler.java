package ru.bytewizard.botanypotsextensions;

import net.darkhax.botanypots.common.impl.BotanyPotsMod;
import net.darkhax.botanypots.common.impl.block.BotanyPotBlock;
import net.darkhax.botanypots.common.impl.block.entity.BotanyPotBlockEntity;
import net.darkhax.botanypots.common.impl.data.recipe.crop.BlockDerivedCrop;
import net.darkhax.botanypots.common.impl.data.recipe.soil.BlockDerivedSoil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import java.util.HashMap;
import java.util.Map;

public final class GrowthScheduler {
    // All accesses are on the logical server thread. No position or chunk references.
    private record Key(Object dimension, BlockDerivedCrop crop, BlockDerivedSoil soil, float modifier) {}
    // Cleared at datapack reload, mode change and server shutdown.
    private static final Map<Key,Integer> durations = new HashMap<>();
    public static Config.Mode mode = Config.Mode.OPTIMIZED;
    private static long epoch;
    private long revision = -1;
    private int duration, phase;
    private float modifier;
    private boolean empty;

    public static void invalidate() {
        epoch++;
        durations.clear();
    }

    public void dirty() { revision = -1; }

    private void refresh(ServerLevel level, BotanyPotBlockEntity pot) {
        duration = 0;
        revision = epoch;
        phase = Config.phase(pot.getBlockPos().asLong(), mode);
        if (!pot.isHopper() || pot.getBlockState().getBlock().getClass() != BotanyPotBlock.class
                || !pot.getSoilItem().is(Items.DIRT) || !pot.getSeedItem().is(Items.OAK_SAPLING)
                || !pot.getHarvestItem().isEmpty()
                || !pot.getSoilItem().getComponentsPatch().isEmpty()
                || !pot.getSeedItem().getComponentsPatch().isEmpty()) return;
        if (!(pot.getOrInvalidateCrop() instanceof BlockDerivedCrop crop)
                || crop.getClass() != BlockDerivedCrop.class
                || crop.getBasicProperties().potPredicate().isPresent()
                || !(pot.getOrInvalidateSoil() instanceof BlockDerivedSoil soil)
                || soil.getClass() != BlockDerivedSoil.class
                || !crop.isGrowthSustained(pot.getRecipeContext(), level)) return;
        modifier = BotanyPotsMod.CONFIG.get().gameplay.global_growth_modifier;
        var key = new Key(level.dimension(), crop, soil, modifier);
        duration = durations.computeIfAbsent(key, k -> pot.getRequiredGrowthTicks());
        checkOutput(pot);
    }

    public void checkOutput(BotanyPotBlockEntity pot) {
        if (duration <= 0) return;
        empty = true;
        for (int slot = 3; slot < 15; slot++) {
            if (!pot.getItem(slot).isEmpty()) {
                empty = false;
                break;
            }
        }
    }

    // Only skip ticks between game events. Harvest, blocked exports and cooldowns
    // always use the installed mod's code, including its loot and tool behavior.
    public boolean advance(ServerLevel level, BotanyPotBlockEntity pot) {
        if (mode == Config.Mode.ORIGINAL || pot.isRemoved() || pot.getLevel() != level) return false;
        if (revision != epoch || Config.due(level.getGameTime(), phase)) refresh(level, pot);
        if (duration <= 0 || !empty || !pot.canBonemeal()
                || !pot.getSoilItem().is(Items.DIRT) || !pot.getSeedItem().is(Items.OAK_SAPLING)
                || !pot.getHarvestItem().isEmpty()
                || modifier != BotanyPotsMod.CONFIG.get().gameplay.global_growth_modifier) return false;
        float next = pot.growthTime() + 1f;
        if (next >= duration || next < 0) return false;
        pot.growthTime.tickUp(level);
        int signal = Config.signal(next, duration);
        if (signal != pot.comparatorLevel) pot.updateComparatorLevel(signal);
        return true;
    }
}
