package ru.bytewizard.botanypotsextensions;

import net.darkhax.botanypots.common.impl.block.entity.BotanyPotBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class OakTest {
    @GameTest(template = "village/plains/plains_lamp_1", timeoutTicks = 120)
    public static void growthAndExport(GameTestHelper h) {
        BlockPos pos = new BlockPos(1, 2, 1);
        h.setBlock(pos.below(), Blocks.CHEST);
        h.setBlock(pos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("botanypots:terracotta_hopper_botany_pot")));
        BotanyPotBlockEntity pot = h.getBlockEntity(pos);
        pot.setSoilItem(Items.DIRT.getDefaultInstance());
        pot.setSeed(Items.OAK_SAPLING.getDefaultInstance());
        long before = Metrics.quickTicks();
        h.runAfterDelay(12, () -> {
            h.assertTrue(Metrics.quickTicks() > before, "No optimized ticks");
            h.assertTrue(pot.growthTime() > 0 && pot.comparatorLevel > 0, "No growth");
            pot.updateGrowthTime(pot.getRequiredGrowthTicks()-1);
        });
        h.runAfterDelay(18, () -> {
            ChestBlockEntity chest = h.getBlockEntity(pos.below());
            h.assertTrue(chest.countItem(Items.OAK_LOG) > 0, "Missing oak logs");
            h.assertTrue(pot.growthTime() < 10, "Harvest did not reset");
            pot.setSeed(Items.STICK.getDefaultInstance());
        });
        h.runAfterDelay(30, () -> {
            h.assertTrue(pot.growthTime() <= 0, "Invalid crop still growing");
            h.succeed();
        });
    }

    @GameTest(template = "ancient_city/city_center/city_center_1", batch = "z_farm", timeoutTicks = 3000)
    public static void farm(GameTestHelper h) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("botanypots:terracotta_hopper_botany_pot"));
        var pots = new BotanyPotBlockEntity[2217];
        for (int i = 0; i < pots.length; i++) {
            BlockPos pos = new BlockPos(1 + i%16, 3 + 2*(i/448), 1 + (i/16)%28);
            h.setBlock(pos.below(), Blocks.BARREL);
            h.setBlock(pos, block);
            pots[i] = h.getBlockEntity(pos);
            pots[i].setSoilItem(Items.DIRT.getDefaultInstance());
            pots[i].setSeed(Items.OAK_SAPLING.getDefaultInstance());
            pots[i].updateGrowthTime(i%200);
        }
        h.assertTrue(pots[0].getRequiredGrowthTicks() == 200, "Expected test recipe of 200 ticks");
        // Warm both paths. Each measurement spans three complete 205-tick cycles.
        int[] windows = {220, 435, 1050, 1665, 2280};
        var modes = new Config.Mode[]{Config.Mode.ORIGINAL, Config.Mode.OPTIMIZED,
            Config.Mode.ORIGINAL, Config.Mode.OPTIMIZED, Config.Mode.SYNCHRONIZED};
        for (int i = 0; i < windows.length; i++) {
            int k = i;
            h.runAfterDelay(windows[i], () -> {
                GrowthScheduler.mode = modes[k];
                GrowthScheduler.invalidate();
                Metrics.profile(h.getLevel().getServer().createCommandSourceStack());
            });
            if (i == 0) continue;
            h.runAfterDelay(windows[i] + 599, () -> {
                h.assertTrue(Metrics.tickCalls() >= 597L * pots.length, "Not all pots ticking");
                h.assertTrue(Metrics.lootRolls() > 6200 && Metrics.lootRolls() < 6600, "Invalid harvest rate");
                h.assertTrue((Metrics.quickTicks() > 0) == (modes[k] != Config.Mode.ORIGINAL), "Wrong path");
            });
        }
        h.runAfterDelay(2890, () -> {
            for (var pot : pots) {
                var out = (net.minecraft.world.level.block.entity.BarrelBlockEntity)
                    h.getLevel().getBlockEntity(pot.getBlockPos().below());
                h.assertTrue(out.countItem(Items.OAK_LOG) >= 13, "Missing production");
            }
            GrowthScheduler.mode = Config.Mode.OPTIMIZED;
            GrowthScheduler.invalidate();
            h.succeed();
        });
    }

    @GameTest(template = "village/plains/plains_lamp_1", batch = "inventory", timeoutTicks = 80)
    public static void inventoryAndBackpressure(GameTestHelper h) {
        BlockPos pos = new BlockPos(1,2,1);
        h.setBlock(pos.below(), Blocks.BARREL);
        h.setBlock(pos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("botanypots:terracotta_hopper_botany_pot")));
        BotanyPotBlockEntity pot = h.getBlockEntity(pos);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
        var at = h.absolutePos(pos);
        player.setPos(at.getX()+0.5, at.getY(), at.getZ()+0.5);
        var inv = player.getInventory();
        inv.clearContent();
        inv.setItem(0, new net.minecraft.world.item.ItemStack(Items.DIRT, 2));
        new FarmJob(player, FarmJob.Action.FILL, 1).batch(player);
        h.assertTrue(pot.getSoilItem().isEmpty() && inv.countItem(Items.DIRT)==2, "Incomplete pair consumed");
        inv.setItem(1, new net.minecraft.world.item.ItemStack(Items.OAK_SAPLING, 2));
        for (int i=0; i<2; i++) new FarmJob(player, FarmJob.Action.FILL, 1).batch(player);
        h.assertTrue(inv.countItem(Items.DIRT)==1 && inv.countItem(Items.OAK_SAPLING)==1, "Duplicate or missing debit");
        var barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity) h.getBlockEntity(pos.below());
        for (int i=0; i<barrel.getContainerSize(); i++)
            barrel.setItem(i, new net.minecraft.world.item.ItemStack(Items.STONE, 64));
        pot.updateGrowthTime(199);
        h.runAfterDelay(4, () -> {
            h.assertTrue(pot.countItem(Items.OAK_LOG)>0, "Harvest lost to full barrel");
            barrel.clearContent();
        });
        h.runAfterDelay(12, () -> {
            h.assertTrue(barrel.countItem(Items.OAK_LOG)>0 && pot.countItem(Items.OAK_LOG)==0, "Retry failed");
            h.succeed();
        });
    }
}
