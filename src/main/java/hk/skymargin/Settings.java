package hk.skymargin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

/** Local preferences only. No account, server, trade or API credentials. */
final class Settings {
    enum TaxMode { AUTO, NORMAL, QUAD }
    enum Sort { SPEED, PROFIT, RETURN }

    static final List<Integer> WINDOWS = List.of(5, 15, 30, 60);
    static final List<Integer> SHARES = List.of(1, 2, 5, 10);
    static final List<Integer> RESERVES = List.of(1200, 2400, 4800, 9600, 55200);
    static final long MAX_BUDGET = 50_000_000_000L;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Logger LOG = Logger.getLogger("SkyMargin");

    long budget = 10_000_000;
    int minutes = 15;
    int share = 5;
    int flipper = 0;
    int reserve = 1200;
    int cashReserve = 20;
    int itemLimit = 20;
    int slots = 5;
    int takeProfit = 10;
    int stopLoss = 5;
    TaxMode taxMode = TaxMode.AUTO;
    Sort sort = Sort.SPEED;
    boolean english;
    boolean soldOnly;
    boolean positionAlerts;
    Set<String> stars = new LinkedHashSet<>();
    Set<EventAlarms.Alarm> alerts = new LinkedHashSet<>();

    static Settings read(Path file) {
        if (Files.isRegularFile(file)) {
            try {
                if (Files.size(file) > 128 * 1024) throw new IOException("Oversized preferences");
                Settings settings = GSON.fromJson(Files.readString(file), Settings.class);
                if (settings != null) {
                    settings.sanitize();
                    return settings;
                }
            } catch (IOException | RuntimeException e) {
                LOG.warning("Could not load SkyMargin preferences. Using defaults.");
            }
        }
        return new Settings();
    }

    Settings copy() { return GSON.fromJson(GSON.toJson(this), Settings.class); }

    void firstRunLanguage(Path file, String language) {
        if (Files.notExists(file)) {
            english = !(language.startsWith("zh_") || language.equals("lzh"));
        }
    }

    private void sanitize() {
        if (budget < 1 || budget > MAX_BUDGET) budget = 10_000_000;
        if (!WINDOWS.contains(minutes)) minutes = 15;
        if (!SHARES.contains(share)) share = 5;
        if (flipper < 0 || flipper > 2) flipper = 0;
        if (!RESERVES.contains(reserve)) reserve = 1200;
        if (!List.of(0, 10, 20, 30, 50).contains(cashReserve)) cashReserve = 20;
        if (!List.of(10, 20, 25, 33, 50, 100).contains(itemLimit)) itemLimit = 20;
        if (!List.of(1, 3, 5, 8).contains(slots)) slots = 5;
        if (!List.of(2, 5, 10, 15, 20, 30).contains(takeProfit)) takeProfit = 10;
        if (!List.of(2, 5, 10, 15, 20, 30).contains(stopLoss)) stopLoss = 5;
        if (taxMode == null) taxMode = TaxMode.AUTO;
        if (sort == null) sort = Sort.SPEED;
        if (stars == null) stars = new LinkedHashSet<>();
        if (alerts == null || alerts.size() > 128) alerts = new LinkedHashSet<>();
        alerts.removeIf(a -> a == null || !a.valid() || a.expires() <= System.currentTimeMillis());
        stars.removeIf(s -> s == null || s.isBlank() || s.length() > 160);
    }

    boolean write(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), "skymargin", ".tmp");
            try {
                Files.writeString(tmp, GSON.toJson(this));
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            LOG.warning("Could not save SkyMargin preferences.");
            return false;
        }
    }

    static long parseBudget(String input) {
        String text = input.trim().toLowerCase(Locale.ROOT);
        if (!text.matches("[0-9]{1,11}(?:\\.[0-9]{1,6})?[kmb]?")) return -1;
        int exponent = switch (text.charAt(text.length() - 1)) {
            case 'k' -> 3;
            case 'm' -> 6;
            case 'b' -> 9;
            default -> 0;
        };
        if (exponent != 0) text = text.substring(0, text.length() - 1);
        try {
            long result = new BigDecimal(text).movePointRight(exponent).longValueExact();
            return result > 0 && result <= MAX_BUDGET ? result : -1;
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    static String budgetText(long coins) {
        if (coins % 1_000_000_000 == 0) return coins / 1_000_000_000 + "b";
        if (coins % 1_000_000 == 0) return coins / 1_000_000 + "m";
        if (coins % 1000 == 0) return coins / 1000 + "k";
        return Long.toString(coins);
    }

    boolean quad(boolean derpy) {
        return taxMode == TaxMode.QUAD || (taxMode == TaxMode.AUTO && derpy);
    }

    // Thousandths of one percent. Avoid double rounding at 1.125%.
    int tax(boolean derpy) {
        return (1250 - flipper * 125) * (quad(derpy) ? 4 : 1);
    }
}
