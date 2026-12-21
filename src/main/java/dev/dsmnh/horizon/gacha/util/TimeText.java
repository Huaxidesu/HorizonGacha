package dev.dsmnh.horizon.gacha.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class TimeText {

    private TimeText() {
    }

    /** 活动倒计时格式：剩余 mm:ss（可超过 59 分钟）。 */
    public static String leftText(long millisLeft) {
        long seconds = Math.max(0L, millisLeft / 1000L);
        return String.format(Locale.ROOT, "剩余 %02d:%02d", seconds / 60L, seconds % 60L);
    }

    public static String mmss(long millis) {
        long seconds = Math.max(0L, millis / 1000L);
        if (seconds >= 3600L) {
            return String.format(Locale.ROOT, "%d小时%02d分", seconds / 3600L, (seconds % 3600L) / 60L);
        }
        return String.format(Locale.ROOT, "%d分%02d秒", seconds / 60L, seconds % 60L);
    }

    public static String clock(long epochMillis) {
        return new SimpleDateFormat("HH:mm:ss").format(new Date(epochMillis));
    }

    public static String clockShort(long epochMillis) {
        return new SimpleDateFormat("HH:mm").format(new Date(epochMillis));
    }

    public static String dateTime(long epochMillis) {
        return new SimpleDateFormat("MM-dd HH:mm").format(new Date(epochMillis));
    }
}
