package com.example.photoviewer;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class TimeUtils {
    private TimeUtils() {}

    public static Date parseIsoDate(String s) {
        if (s == null) return null;
        try {
            String trimmed = s.trim();
            if (trimmed.length() >= 19) trimmed = trimmed.substring(0, 19);
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault());
            sdf.setLenient(false);
            return sdf.parse(trimmed);
        } catch (Exception e) {
            return null;
        }
    }

    public static String toRelativeTime(Date date) {
        if (date == null) return "-";
        long diffMs = System.currentTimeMillis() - date.getTime();
        if (diffMs < 0) diffMs = 0;

        long diffSec = diffMs / 1000;
        if (diffSec < 60) return "방금";

        long diffMin = diffSec / 60;
        if (diffMin < 60) return diffMin + "분 전";

        long diffHour = diffMin / 60;
        if (diffHour < 24) return diffHour + "시간 전";

        long diffDay = diffHour / 24;
        if (diffDay < 7) return diffDay + "일 전";

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        return sdf.format(date);
    }

    public static String formatDateTime(Date date) {
        if (date == null) return "-";
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        return sdf.format(date);
    }
}
