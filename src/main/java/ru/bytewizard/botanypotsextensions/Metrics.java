package ru.bytewizard.botanypotsextensions;

import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

public final class Metrics {
    private static long calls, fast, rolls, attempts, items, totalNs, lootNs, exportNs;
    public static long signals;
    private static int ticks, remaining;
    private static boolean pending;
    private static CommandSourceStack observer;
    private static String last = "";

    static long lootRolls() { return rolls; }
    static long tickCalls() { return calls; }
    static long quickTicks() { return fast; }
    public static long start() { return remaining > 0 ? System.nanoTime() : 0; }
    public static void tick(long start, boolean quick) {
        calls++;
        if (quick) fast++;
        if (start != 0) totalNs += System.nanoTime() - start;
    }
    public static void loot(long start) {
        rolls++;
        if (start != 0) lootNs += System.nanoTime() - start;
    }
    public static void export(long start, int count) {
        attempts++;
        items += count;
        if (start != 0) exportNs += System.nanoTime() - start;
    }

    public static void reset() {
        calls = fast = rolls = attempts = items = totalNs = lootNs = exportNs = signals = 0;
        ticks = remaining = 0;
        pending = false;
        observer = null;
    }
    public static void clear() { reset(); last = ""; }
    public static void profile(CommandSourceStack src) {
        clear();
        observer = src;
        pending = true;
    }
    public static void pre() {
        if (!pending) return;
        var source = observer;
        reset();
        observer = source;
        remaining = 600;
    }
    private static String report() {
        int n = Math.max(1, ticks);
        return String.format(Locale.ROOT,
            "%s | %d тиков | горшков/тик %.1f | быстрых %.1f%% | дроп %d | экспорт %d шт. за %d попыток | компараторы %d",
            GrowthScheduler.mode, ticks, (double)calls/n, 100.0*fast/Math.max(1,calls), rolls, items, attempts, signals);
    }
    public static String stats() {
        return report() + (remaining > 0 ? " | осталось " + remaining : last.isEmpty() ? "" : "\nПоследний замер: " + last);
    }
    public static void post() {
        if (pending) return;
        ticks++;
        if (remaining > 0 && --remaining == 0) {
            last = report() + String.format(Locale.ROOT,
                "\nмс/тик на горшки %.3f, в том числе дроп %.3f, экспорт %.3f",
                totalNs/1e6/ticks, lootNs/1e6/ticks, exportNs/1e6/ticks);
            observer.sendSuccess(() -> Component.literal(last), false);
            reset();
        } else if (remaining == 0 && ticks >= 1200) reset();
    }
}
