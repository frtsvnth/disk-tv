package ru.tuvio.tools.dlnaclient;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.Collator;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class SortPreferences {
    private final SharedPreferences prefs;

    SortPreferences(Context context) {
        this(context.getSharedPreferences("browse_settings", Context.MODE_PRIVATE));
    }

    SortPreferences(SharedPreferences prefs) { this.prefs = prefs; }

    int field() {
        try {
            return Math.max(0, Math.min(4, prefs.getInt("field", 0)));
        } catch (ClassCastException e) {
            return 0;
        }
    }

    boolean descending() { return prefs.getBoolean("descending", false); }
    boolean foldersFirst() { return prefs.getBoolean("folders_first", true); }
    void field(int value) { prefs.edit().putInt("field", value).apply(); }
    void descending(boolean value) { prefs.edit().putBoolean("descending", value).apply(); }
    void foldersFirst(boolean value) { prefs.edit().putBoolean("folders_first", value).apply(); }

    void sort(List<DmsItem> items) {
        int field = field();
        boolean reverse = descending();
        boolean folders = foldersFirst();
        if (field == 2) {
            if (reverse) Collections.reverse(items);
            // List.sort is stable, preserving the requested server order within each group.
            if (folders) items.sort(Comparator.comparing(item -> !item.isFolder));
            return;
        }

        Collator names = Collator.getInstance();
        names.setStrength(Collator.SECONDARY);
        Map<DmsItem, Long> dates = new IdentityHashMap<>();
        if (field == 3) {
            for (DmsItem item : items) dates.put(item, MediaDetails.date(item.date));
        }
        items.sort((a, b) -> {
            if (folders && a.isFolder != b.isFolder) return a.isFolder ? -1 : 1;
            if (field != 0) {
                long av = field == 1 ? a.size : field == 3 ? dates.get(a) : a.durationMs;
                long bv = field == 1 ? b.size : field == 3 ? dates.get(b) : b.durationMs;
                // Unknown metadata always belongs at the end, even in descending order.
                if (av <= 0 && bv > 0) return 1;
                if (bv <= 0 && av > 0) return -1;
                if (av > 0 && av != bv) return reverse ? Long.compare(bv, av) : Long.compare(av, bv);
            }
            return reverse ? compareTitles(names, b.title, a.title) : compareTitles(names, a.title, b.title);
        });
    }

    /** Compare digit runs by magnitude, including episode numbers too long for a long. */
    private static int compareTitles(Collator names, String a, String b) {
        int i = 0, j = 0;
        while (true) {
            int left = i, right = j;
            while (i < a.length() && !digit(a.charAt(i))) i++;
            while (j < b.length() && !digit(b.charAt(j))) j++;
            // Episodes often share long identical prefixes. Skip allocation and
            // locale collation for those runs without changing alphabetic order.
            if (i - left != j - right || !a.regionMatches(left, b, right, i - left)) {
                int text = names.compare(a.substring(left, i), b.substring(right, j));
                if (text != 0) return text;
            }
            if (i == a.length() || j == b.length()) {
                return Boolean.compare(i < a.length(), j < b.length());
            }
            while (i < a.length() && a.charAt(i) == '0') i++;
            while (j < b.length() && b.charAt(j) == '0') j++;
            left = i;
            right = j;
            while (i < a.length() && digit(a.charAt(i))) i++;
            while (j < b.length() && digit(b.charAt(j))) j++;
            int length = Integer.compare(i - left, j - right);
            if (length != 0) return length;
            while (left < i) {
                int digit = Character.compare(a.charAt(left++), b.charAt(right++));
                if (digit != 0) return digit;
            }
        }
    }

    private static boolean digit(char value) { return value >= '0' && value <= '9'; }
}
