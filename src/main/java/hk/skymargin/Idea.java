package hk.skymargin;

/** Bazaar prices are per unit. BIN prices refer to the full lot, including its count. */
record Idea(String key, String id, String name, int count, double buy, double sell, double fees,
            Details details) {
    sealed interface Details permits Order, Lot {}
    record Order(double minutes, long sellsWeek, long buysWeek, long bidDepth, long askDepth,
                 double breakEven, double quickExit, double priceDropNet, int tax) implements Details {}
    record Lot(long listingFee, long timeReserve, long claimTax, long nextPrice, int profiles,
               int sales, int samples, long soldReference, long ends, String tier, String auctionId)
            implements Details {}

    boolean isOrder() { return details instanceof Order; }
    double cost() { return isOrder() ? buy * count : buy; }
    double required() { return details instanceof Lot lot ? buy + lot.listingFee + lot.timeReserve : cost(); }
    double profit() { return Math.rint(((isOrder() ? sell * count : sell) - cost() - fees) * 10.0) / 10.0; }
    double roi() { return profit() / required() * 100.0; }
    double hourly() { return details instanceof Order order ? profit() * 60 / order.minutes : 0; }

    boolean matches(String query) {
        return MarketJson.matches(query, id, name);
    }
}
