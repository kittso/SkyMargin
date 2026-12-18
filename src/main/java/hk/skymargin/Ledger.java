package hk.skymargin;

import com.google.gson.Gson;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Single-profile manual journal. No credentials, character names, sent orders or inferred executions. */
final class Ledger {
    static final long LIMIT = 50_000_000_000_000L; // 5T coins in tenths
    static final int MAX_COUNT = 1_000_000;
    private static final Gson JSON = new Gson();
    private static final int MAX_ROWS = 20000;
    enum Action { DEPOSIT, WITHDRAW, BUY, SELL, MARK }
    enum Error { NONE, INVALID, BALANCE, UNITS, FULL, DISK, CHANGED, PROTECTED }
    record Entry(Action action, long time, int lot, String id, String name, boolean ah, int count, long gross, long fee) {
        static Entry cash(boolean add, long time, long value) {
            return new Entry(add ? Action.DEPOSIT : Action.WITHDRAW, time, 0, "", "", false, 0, value, 0);
        }
        static Entry buy(long time, String id, String name, boolean ah, int count, long paid, long extra) {
            return new Entry(Action.BUY, time, 0, id, name, ah, count, paid, extra);
        }
        static Entry sell(long time, Lot lot, int count, long gross, long fee) {
            return new Entry(Action.SELL, time, lot.no, lot.id, lot.name, lot.ah, count, gross, fee);
        }
        static Entry mark(long time, Lot lot, long amount) {
            return new Entry(Action.MARK, time, lot.no, lot.id, lot.name, lot.ah, lot.count, amount, 0);
        }
    }
    record Lot(int no, String id, String name, boolean ah, int count, long cost, long time, long mark, long markedAt) {
        long costFor(int units) { return portion(cost, units, count); }
    }
    record Line(Entry entry, long change, long profit, long cash) {}
    record State(long cash, long funded, long cost, long realized, List<Lot> lots, List<Line> lines) {
        boolean empty() { return lines.isEmpty(); }
        long base() { return cash + cost; }
        long realizedSince(long from) {
            long total = 0;
            for (var line : lines) if (line.entry.time >= from) total += line.profit;
            return total;
        }
    }
    private record Records(int version, List<Entry> entries) {}
    static final class Invalid extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        final Error reason;
        Invalid(Error error) { super(error.name()); reason = error; }
    }
    private final Path file;
    private String disk;
    private List<Entry> entries = List.of();
    private State state = replay(List.of());
    private boolean protectedFile, usingBackup;

    Ledger(Path file) {
        this.file = file;
        if (Files.notExists(file)) return;
        try {
            load(file);
        } catch (RuntimeException | IOException bad) {
            protectedFile = true;
            try {
                load(backup());
                usingBackup = true;
            } catch (RuntimeException | IOException ignored) {
                // A damaged journal must never be replaced by an empty one.
            }
        }
    }
    State state() { return state; }
    boolean protectedFile() { return protectedFile; }
    boolean usingBackup() { return usingBackup; }
    private Path backup() { return file.resolveSibling(file.getFileName() + ".bak"); }
    private static String read(Path path) throws IOException {
        if (!Files.isRegularFile(path) || Files.isSymbolicLink(path) || Files.size(path) > 16 * 1024 * 1024)
            throw new IOException("Invalid journal");
        return Files.readString(path);
    }
    private void load(Path path) throws IOException {
        String text = read(path);
        var rows = JSON.fromJson(text, Records.class);
        if (rows == null || rows.version != 1 || rows.entries == null) throw new IOException("Unknown journal");
        State loaded = replay(rows.entries);
        state = loaded;
        entries = List.copyOf(rows.entries);
        disk = text;
    }
    static long parse(String raw) {
        String input = raw.trim().toLowerCase(Locale.ROOT);
        if (!input.matches("(?:[0-9]{1,14}|[0-9]{1,3}(?:,[0-9]{3}){1,4})(?:\\.[0-9]{1,10})?[kmbt]?")) return -1;
        int scale = switch (input.charAt(input.length() - 1)) {
            case 'k' -> 3;
            case 'm' -> 6;
            case 'b' -> 9;
            case 't' -> 12;
            default -> 0;
        };
        try {
            String number = (scale == 0 ? input : input.substring(0, input.length() - 1)).replace(",", "");
            long result = new BigDecimal(number).movePointRight(scale + 1).longValueExact();
            return result >= 0 && result <= LIMIT ? result : -1;
        } catch (ArithmeticException | NumberFormatException invalid) { return -1; }
    }

    static long portion(long total, long units, long all) {
        if (total < 0 || all <= 0 || units <= 0 || units > all) throw new Invalid(Error.UNITS);
        return BigInteger.valueOf(total).multiply(BigInteger.valueOf(units)).divide(BigInteger.valueOf(all)).longValueExact();
    }
    static State replay(List<Entry> rows) {
        if (rows.size() > MAX_ROWS) throw new Invalid(Error.FULL);
        var opened = new LinkedHashMap<Integer,Lot>();
        var lines = new ArrayList<Line>();
        long cash = 0, realized = 0, cost = 0, funded = 0;
        for (var e : rows) {
            if (e == null || e.action == null || e.gross < 1 || e.gross > LIMIT || e.fee < 0 || e.fee > LIMIT
                    || e.time < EventBook.EPOCH || e.time > 4_102_444_800_000L || e.id == null || e.name == null)
                throw new Invalid(Error.INVALID);
            long before = cash, profit = 0;
            switch (e.action) {
                case DEPOSIT, WITHDRAW -> {
                    if (e.lot != 0 || !e.id.isEmpty() || !e.name.isEmpty() || e.ah || e.count != 0 || e.fee != 0)
                        throw new Invalid(Error.INVALID);
                    long flow = e.action == Action.DEPOSIT ? e.gross : -e.gross;
                    funded += flow;
                    cash += flow;
                }
                case BUY -> {
                    if (e.lot != 0 || !MarketJson.validId(e.id) || !Character.isLetterOrDigit(e.id.charAt(0))
                            || e.name.isBlank() || !MarketJson.clean(e.name).equals(e.name) || e.name.length() > 160)
                        throw new Invalid(Error.INVALID);
                    if (e.count < 1 || e.count > MAX_COUNT || e.ah && e.count != 1 || e.gross < e.count)
                        throw new Invalid(Error.UNITS);
                    long amount = e.gross + e.fee;
                    int no = lines.size() + 1;
                    opened.put(no, new Lot(no, e.id, e.name, e.ah, e.count, amount, e.time, 0, 0));
                    cash -= amount;
                    cost += amount;
                }
                case SELL, MARK -> {
                    var lot = opened.get(e.lot);
                    if (lot == null || e.count < 1 || e.count > lot.count || e.ah != lot.ah ||
                            !e.id.equals(lot.id) || !e.name.equals(lot.name)) throw new Invalid(Error.UNITS);
                    if (e.action == Action.MARK) {
                        if (!e.ah || e.fee != 0) throw new Invalid(Error.INVALID);
                        opened.put(e.lot, new Lot(lot.no, lot.id, lot.name, true, 1, lot.cost, lot.time, e.gross, e.time));
                    } else {
                        long original = lot.costFor(e.count);
                        profit = e.gross - e.fee - original;
                        cash += e.gross - e.fee;
                        cost -= original;
                        realized += profit;
                        if (e.count == lot.count) opened.remove(e.lot);
                        else opened.put(e.lot, new Lot(lot.no, lot.id, lot.name, false, lot.count - e.count,
                                lot.cost - original, lot.time, 0, 0));
                    }
                }
            }
            if (cash < 0) throw new Invalid(Error.BALANCE);
            if (cash + cost > LIMIT || Math.abs(funded) > LIMIT || Math.abs(realized) > LIMIT)
                throw new Invalid(Error.FULL);
            lines.add(new Line(e, cash - before, profit, cash));
        }
        return new State(cash, funded, cost, realized, List.copyOf(opened.values()), List.copyOf(lines));
    }
    State preview(Entry entry) {
        var copy = new ArrayList<>(entries);
        copy.add(entry);
        return replay(copy);
    }
    Error add(Entry e) {
        var next = new ArrayList<>(entries);
        next.add(e);
        return persist(next);
    }
    Error undo() {
        if (entries.isEmpty()) return Error.INVALID;
        return persist(entries.subList(0, entries.size() - 1));
    }
    private static void replace(Path to, String text) throws IOException {
        Path tmp = Files.createTempFile(to.getParent(), "skymargin-capital", ".tmp");
        try {
            Files.writeString(tmp, text);
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
    private Error persist(List<Entry> next) {
        if (protectedFile) return Error.PROTECTED;
        try {
            State after = replay(next);
            String encoded = JSON.toJson(new Records(1, next));
            if (encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 16 * 1024 * 1024) return Error.FULL;
            Files.createDirectories(file.getParent());
            if (disk == null ? !Files.notExists(file) : Files.notExists(file) || !read(file).equals(disk)) return Error.CHANGED;
            if (disk != null) replace(backup(), disk);
            replace(file, encoded);
            disk = encoded;
            entries = List.copyOf(next);
            state = after;
            return Error.NONE;
        } catch (Invalid error) {
            return error.reason;
        } catch (IOException | RuntimeException e) {
            return Error.DISK;
        }
    }
}
