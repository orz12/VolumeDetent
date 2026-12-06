package io.github.orz12.volumedetent;

import java.util.TreeSet;

/** 音量键允许停下的用户档位。0 表示静音，不写进列表。上限用系统当前值，不写死。 */
public final class Levels {

    private static final int[] RECOMMENDED_STOPS = {1, 2, 4, 8, 16, 24, 32, 48, 64, 80, 112};

    private Levels() {
    }

    /** 推荐方案：低档更密，最后一档是当前系统上限。 */
    public static int[] recommended(int max) {
        TreeSet<Integer> set = new TreeSet<>();
        if (max < 1) {
            return new int[0];
        }
        for (int stop : RECOMMENDED_STOPS) {
            if (stop < max) {
                set.add(stop);
            }
        }
        set.add(max);
        return toArray(set);
    }

    /** maxInclusive 小于 1 时不设上限。空字符串得到空数组，不偷偷换成推荐方案。 */
    public static int[] parse(String raw, int maxInclusive) {
        int ceiling = maxInclusive > 0 ? maxInclusive : Integer.MAX_VALUE;
        TreeSet<Integer> set = new TreeSet<>();
        if (raw != null) {
            for (String part : raw.split("[,，;；\\s]+")) {
                if (part.isEmpty()) {
                    continue;
                }
                try {
                    int value = Integer.parseInt(part.trim());
                    if (value >= 1 && value <= ceiling) {
                        set.add(value);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return toArray(set);
    }

    public static String format(int[] levels) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < levels.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(levels[i]);
        }
        return sb.toString();
    }

    public static String formatSpaced(int[] levels) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < levels.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(levels[i]);
        }
        return sb.toString();
    }

    /**
     * 音量加走向比当前更大的下一档，音量减走向更小的上一档。
     * 已经到顶或到底时停在原地；比最小一档还低时减到 0。
     */
    public static int adjacent(int user, int direction, int[] levels, int userMax) {
        int ceiling = Math.max(userMax, 0);
        if (direction > 0) {
            for (int level : levels) {
                if (level > user && level <= ceiling) {
                    return level;
                }
            }
            return Math.min(Math.max(user, 0), ceiling);
        }
        for (int i = levels.length - 1; i >= 0; i--) {
            int level = levels[i];
            if (level < user && level <= ceiling) {
                return level;
            }
        }
        return 0;
    }

    private static int[] toArray(TreeSet<Integer> set) {
        int[] levels = new int[set.size()];
        int i = 0;
        for (int value : set) {
            levels[i++] = value;
        }
        return levels;
    }
}
