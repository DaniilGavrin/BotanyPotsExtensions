package ru.bytewizard.botanypotsextensions;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.Locale;
import static net.minecraft.commands.Commands.*;

@Mod("botanypotsextensions")
public final class BotanyPotsExtensions {
    public BotanyPotsExtensions() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(BotanyPotsExtensions::register);
        bus.addListener((OnDatapackSyncEvent event) -> {
            if (event.getPlayer() == null) GrowthScheduler.invalidate();
        });
        bus.addListener((ServerTickEvent.Pre event) -> Metrics.pre());
        bus.addListener((ServerTickEvent.Post event) -> {
            Metrics.post();
            FarmJob.tick(event.getServer());
        });
        bus.addListener((ServerStoppedEvent event) -> {
            FarmJob.stop();
            Metrics.clear();
            GrowthScheduler.mode = Config.Mode.OPTIMIZED;
            GrowthScheduler.invalidate();
        });
    }

    private static int tell(CommandSourceStack src, String text) {
        src.sendSuccess(() -> Component.literal("[BotanyExt] " + text), false);
        return 1;
    }

    private static void register(RegisterCommandsEvent event) {
        var root = literal("botanyext").requires(src -> src.hasPermission(2));
        var modes = literal("mode").executes(c -> tell(c.getSource(), GrowthScheduler.mode.name()));
        for (var mode : Config.Mode.values()) {
            modes.then(literal(mode.name().toLowerCase(Locale.ROOT)).executes(c -> {
                GrowthScheduler.mode = mode;
                GrowthScheduler.invalidate();
                Metrics.clear();
                return tell(c.getSource(), "Режим " + mode);
            }));
        }
        root.then(modes);
        root.then(literal("stats").executes(c -> tell(c.getSource(), Metrics.stats())));
        root.then(literal("profile").executes(c -> {
            Metrics.profile(c.getSource());
            return tell(c.getSource(), "Замер начат на 600 серверных тиков.");
        }));
        root.then(literal("cancel").executes(c -> {
            FarmJob.stop();
            return tell(c.getSource(), "Очередь очищена.");
        }));
        for (var action : FarmJob.Action.values()) {
            root.then(literal(action.name().toLowerCase(Locale.ROOT))
                .executes(c -> FarmJob.start(c.getSource().getPlayerOrException(), action, 32))
                .then(argument("radius", IntegerArgumentType.integer(1, 128))
                    .executes(c -> FarmJob.start(c.getSource().getPlayerOrException(), action,
                        IntegerArgumentType.getInteger(c, "radius")))));
        }
        event.getDispatcher().register(root);
    }
}
