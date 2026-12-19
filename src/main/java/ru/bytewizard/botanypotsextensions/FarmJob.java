package ru.bytewizard.botanypotsextensions;

import net.darkhax.botanypots.common.impl.block.entity.BotanyPotBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.*;

final class FarmJob {
    enum Action { FILL, SCAN, SYNC, SPREAD }
    private static FarmJob active;
    private final UUID owner;
    private final ServerLevel level;
    private final Action action;
    private final List<BlockPos> queue = new ArrayList<>();
    private int index, changed, missing, dirt, seeds;
    private final long started;

    FarmJob(ServerPlayer player, Action action, int radius) {
        owner = player.getUUID();
        level = player.serverLevel();
        this.action = action;
        started = level.getGameTime();
        var center = player.blockPosition();
        for (int x = (center.getX()-radius)>>4; x <= (center.getX()+radius)>>4; x++) {
            for (int z = (center.getZ()-radius)>>4; z <= (center.getZ()+radius)>>4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x,z);
                if (chunk == null) continue;
                for (var be : chunk.getBlockEntities().values()) {
                    if (be instanceof BotanyPotBlockEntity pot && pot.isHopper()
                            && Math.abs(center.getX()-be.getBlockPos().getX()) <= radius
                            && Math.abs(center.getY()-be.getBlockPos().getY()) <= radius
                            && Math.abs(center.getZ()-be.getBlockPos().getZ()) <= radius)
                        queue.add(pot.getBlockPos().immutable());
                }
            }
        }
        queue.sort(Comparator.comparingDouble(center::distSqr));
    }

    static int start(ServerPlayer player, Action action, int radius) {
        if (active != null) {
            player.sendSystemMessage(Component.literal("Задание уже выполняется."));
            return 0;
        }
        active = new FarmJob(player, action, radius);
        player.sendSystemMessage(Component.literal(action + " | найдено горшков " + active.queue.size()));
        return 1;
    }

    static void stop() { active = null; }
    static void tick(MinecraftServer server) {
        if (active == null) return;
        var player = server.getPlayerList().getPlayer(active.owner);
        if (player == null || !player.isAlive() || player.serverLevel() != active.level
                || !player.hasPermissions(2) || active.batch(player)) stop();
    }

    boolean batch(ServerPlayer player) {
        int end = Math.min(index + Config.BATCH, queue.size());
        // Spread the one-time resets across 200 server ticks for the farm's KubeJS recipe.
        if (action == Action.SPREAD) {
            long elapsed = level.getGameTime() - started;
            end = (int)Math.min(end, ((elapsed + 1) * queue.size() + 199) / 200);
        }
        while (index < end) {
            var pos = queue.get(index++);
            var chunk = level.getChunkSource().getChunkNow(pos.getX()>>4, pos.getZ()>>4);
            if (chunk == null || !(chunk.getBlockEntities().get(pos) instanceof BotanyPotBlockEntity pot)
                    || pot.isRemoved() || !pot.isHopper() || !level.mayInteract(player, pos)) continue;
            var soil = pot.getSoilItem();
            var seed = pot.getSeedItem();
            if ((!soil.isEmpty() && !soil.is(Items.DIRT)) ||
                (!seed.isEmpty() && !seed.is(Items.OAK_SAPLING))) continue;
            boolean planted = !soil.isEmpty() && !seed.isEmpty();
            if (action == Action.SCAN) {
                if (planted) changed++;
                if (soil.isEmpty()) dirt++;
                if (seed.isEmpty()) seeds++;
            } else if (action == Action.FILL && !planted) {
                plant(player.getInventory(), pot, soil.isEmpty(), seed.isEmpty());
            } else if (planted && (action == Action.SYNC || action == Action.SPREAD)
                    && pot.getHarvestItem().isEmpty() && pot.getOrInvalidateCrop() != null) {
                // A manual reset only ever subtracts progress, never creates a harvest.
                int period = pot.getRequiredGrowthTicks();
                if (period <= 0) continue;
                long phase = action == Action.SPREAD ? 0
                    : Math.floorMod(level.getGameTime() - started, period);
                if (phase <= pot.growthTime()) {
                    pot.updateGrowthTime(phase);
                    pot.setChanged();
                    changed++;
                }
            }
        }
        if (index < queue.size()) return false;
        player.sendSystemMessage(Component.literal(action + " | " +
            (action == Action.SCAN ? "дубов " + changed + ", нужно земли " + dirt + ", саженцев " + seeds
                : "изменено " + changed + "/" + queue.size() + ", не хватило ресурсов " + missing
                    + ", потрачено земли " + dirt + ", саженцев " + seeds)));
        return true;
    }

    private static int find(Inventory inv, Item item) {
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(item) && stack.getComponentsPatch().isEmpty()) return i;
        }
        return -1;
    }

    private void plant(Inventory inv, BotanyPotBlockEntity pot, boolean soil, boolean seed) {
        int a = soil ? find(inv, Items.DIRT) : -1;
        int b = seed ? find(inv, Items.OAK_SAPLING) : -1;
        if ((soil && a < 0) || (seed && b < 0)) { missing++; return; }
        if (soil) pot.setSoilItem(inv.removeItem(a, 1));
        if (seed) pot.setSeed(inv.removeItem(b, 1));
        var crop = pot.getOrInvalidateCrop();
        if (pot.getOrInvalidateSoil() == null || crop == null ||
                !crop.isGrowthSustained(pot.getRecipeContext(), level)) {
            if (seed) { inv.add(pot.getSeedItem().copy()); pot.setSeed(ItemStack.EMPTY); }
            if (soil) { inv.add(pot.getSoilItem().copy()); pot.setSoilItem(ItemStack.EMPTY); }
        } else {
            if (soil) dirt++;
            if (seed) seeds++;
            changed++;
        }
        inv.setChanged();
    }
}
