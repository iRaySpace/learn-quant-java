import java.util.Arrays;

/**
 * Order fill
 *
 * A seller offers 100 shares at $50.00. 10 traders buy 1 share at a time
 * until the order is fully filled. They should buy exactly 100 shares and
 * the seller should be paid exactly $5,000.00.
 *
 * This is a simulation for learning locks. It does not connect to a market.
 *
 * Run: java OrderFill.java (Java 11 or newer)
 */
public class OrderFill {

    private static final int ROUNDS = 5;
    private static final int ORDER_SIZE = 100;
    private static final int TRADERS = 10;
    private static final int PRICE_CENTS = 5_000;

    public static void main(String[] args) throws InterruptedException {
        for (int r = 0; r < ROUNDS; r++) {
            System.out.printf("== Round %d ==\n", r);
            final Round round = new Round();
            final boolean correct = round.run();
            round.printInfo();
            System.out.println(
                    correct ? "SUCCESS! ORDER_SIZE matched, sharesLeft is zero, and owed matched with sellerCash"
                            : "FAIL!");
            System.out.printf("== Round %d ==\n", r);
        }
    }

    private static class Round {

        private int sharesLeft = ORDER_SIZE;
        private long sellerCash = 0L;

        private int filled = 0;
        private long owed = 0L;

        private final Object lock = new Object();

        public boolean run() throws InterruptedException {
            int[] bought = new int[TRADERS];
            Thread[] threads = new Thread[TRADERS];

            for (int t = 0; t < TRADERS; t++) {
                final int id = t;
                threads[t] = new Thread(() -> {
                    try {
                        bought[id] = trade();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                });
            }

            for (Thread t : threads)
                t.start();
            for (Thread t : threads)
                t.join();

            // Accumulators
            for (int b : bought) {
                this.filled = this.filled + b;
            }
            this.owed = this.filled * PRICE_CENTS;

            // System.out.println("Traders' bought: " + Arrays.toString(bought));

            return filled == ORDER_SIZE && sharesLeft == 0 && sellerCash == owed;
        }

        public void printInfo() {
            System.out.printf("Bought: %3d, shares left: %3d, paid: $%d of $%d\n",
                    filled, sharesLeft, sellerCash / 100, owed / 100);
        }

        private int trade() throws InterruptedException {
            int currentShares = 0;
            while (true) {
                Thread.sleep(1);
                if (this.sell())
                    currentShares = currentShares + 1;
                else
                    return currentShares;
            }
        }

        private boolean sell() {
            synchronized (lock) {
                if (this.sharesLeft > 0) {
                    this.sharesLeft = this.sharesLeft - 1;
                    this.sellerCash = this.sellerCash + PRICE_CENTS;
                    return true;
                } else {
                    return false;
                }
            }
        }

    }

}
