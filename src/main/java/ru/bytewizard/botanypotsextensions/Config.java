package ru.bytewizard.botanypotsextensions;

public final class Config {
    public enum Mode { ORIGINAL, SYNCHRONIZED, OPTIMIZED }
    public static final int GROUPS = 32;
    public static final int BATCH = 50;
    private Config() {}

    // Align validation work to the world clock without resetting crop progress.
    public static int phase(long position, Mode mode) {
        if (mode == Mode.SYNCHRONIZED) return 0;
        long hash = (position ^ (position >>> 33)) * 0xff51afd7ed558ccdL;
        return (int)(hash ^ (hash >>> 33)) & (GROUPS - 1);
    }

    public static boolean due(long time, int phase) {
        return ((time + phase) & (GROUPS - 1)) == 0;
    }

    public static int signal(float progress, int required) {
        return (int)Math.ceil(14f * (progress / required));
    }
}
