package hk.skymargin;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

// All formatting runs on the UI thread.
final class Numbers {
    private static final DecimalFormat EXACT = format("#,##0.#");
    private static final DecimalFormat SHORT = format("0.##");
    private static final DecimalFormat DECIMAL = format("0.0");
    private static final DecimalFormat TAX = format("0.###");
    private static final String[] UNITS = {"", "k", "m", "b", "t"};

    private Numbers() {}

    private static DecimalFormat format(String pattern) {
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT));
    }

    static String coins(double n) { return EXACT.format(n); }
    static String percent(double n) { return DECIMAL.format(n) + "%"; }
    static String tax(int n) { return TAX.format(n / 1000.0) + "%"; }
    static String minutes(double n) { return DECIMAL.format(n) + " min"; }

    static String compact(double n) {
        int unit = 0;
        while (unit < UNITS.length - 1 && Math.abs(n) >= 999.995) {
            n /= 1000;
            unit++;
        }
        return SHORT.format(n) + UNITS[unit];
    }

    static String age(long ms) {
        long seconds = Math.max(0, ms / 1000);
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return seconds / 60 + "m " + seconds % 60 + "s";
        return seconds / 3600 + "h " + seconds / 60 % 60 + "m";
    }
}
