# TODO

Review of `Order` / `OrderBook` on 2026-11-27. All 13 tests pass.

- Correctness items: write the failing test first, then fix.
- Performance items: change nothing until a benchmark shows it's needed. That includes BigDecimal.

## 1. Fix now (test-first)

- [ ] **Reject a `null` price in the `Order` constructor (`Objects.requireNonNull`) and make the fields `final`.**
  Reproduced on the current code:
  ```java
  book.add(new Order("BID", null));                  // accepted; getBestBid() returns null, so the book looks empty
  book.add(new Order("BID", new BigDecimal("100"))); // NPE inside sort(), after the order was already appended
  book.add(new Order("ASK", new BigDecimal("100"))); // rests instead of trading: bid 100 and ask 100 are both in the book
  ```
  Test: `assertThrows(NullPointerException.class, () -> new Order("BID", null))`.

- [ ] **Make the side an enum: `enum Side { BID, ASK }`.**
  Today `new Order("bid", ...)` compiles and only fails inside `add()`. The side is also string-compared twice per
  order: in `add`, then again in `matchOrder`, whose last line silently returns `false` for an unknown side.
  With an enum, `add` picks "this side / other side" once in a `switch` and the `throw` branch goes away.
  Reject a `null` side the same way as the price.

- [ ] **Add a test: equal prices with different scales trade.** `BID 100.00`, then `ASK 100`, then both sides are
  empty. It passes today because the book uses `compareTo`. It protects you when prices get stored or compared
  differently (section 2): `new BigDecimal("100").equals(new BigDecimal("100.00"))` is `false`.

- [ ] Remove the `order == null` checks in `getBestBid` / `getBestAsk`. A null order can't get into the lists:
  `add(null)` already throws on `getSide()`.

- [ ] Delete `App.java` and `AppTest.java` (archetype leftovers: `Hello World!` and `assertTrue(true)`).

## 2. Performance: measure first (this answers the BigDecimal question)

- [ ] **Write down your target before measuring.** For example: "`add()` takes at most ___ ns with ___ resting
  orders per side." Without a target, don't optimize anything; the numbers are just your baseline.

- [ ] **Add JMH to `pom.xml`** (test scope, same project, no new module):
  ```xml
  <!-- in <properties> -->
  <jmh.version>1.37</jmh.version>

  <!-- in <dependencies> -->
  <dependency>
    <groupId>org.openjdk.jmh</groupId>
    <artifactId>jmh-core</artifactId>
    <version>${jmh.version}</version>
    <scope>test</scope>
  </dependency>

  <!-- in <pluginManagement>: replace the existing maven-compiler-plugin entry, add exec-maven-plugin -->
  <plugin>
    <artifactId>maven-compiler-plugin</artifactId>
    <version>3.13.0</version>
    <configuration>
      <!-- explicit path: JDK 23+ no longer runs annotation processors just because they're on the classpath -->
      <annotationProcessorPaths>
        <path>
          <groupId>org.openjdk.jmh</groupId>
          <artifactId>jmh-generator-annprocess</artifactId>
          <version>${jmh.version}</version>
        </path>
      </annotationProcessorPaths>
    </configuration>
  </plugin>
  <plugin>
    <groupId>org.codehaus.mojo</groupId>
    <artifactId>exec-maven-plugin</artifactId>
    <version>3.7.0</version>
    <configuration>
      <executable>java</executable>
      <classpathScope>test</classpathScope>
    </configuration>
  </plugin>
  ```
  `mvn test` still runs only the real tests afterwards (checked).

- [ ] **Add the benchmark** at `src/test/java/com/irayspacii/orderbook/bench/OrderBookBench.java`
  (use `Side.BID` / `Side.ASK` once the enum item is done):
  ```java
  package com.irayspacii.orderbook.bench;

  import java.math.BigDecimal;
  import java.util.concurrent.TimeUnit;

  import org.openjdk.jmh.annotations.*;

  import com.irayspacii.orderbook.Order;
  import com.irayspacii.orderbook.OrderBook;

  @State(Scope.Thread)
  @BenchmarkMode(Mode.AverageTime)
  @OutputTimeUnit(TimeUnit.NANOSECONDS)
  @Warmup(iterations = 5, time = 1)
  @Measurement(iterations = 5, time = 1)
  @Fork(3)
  public class OrderBookBench {

      static final long MID = 1_000_000; // in cents: 10000.00

      @Param({"10", "100", "1000", "10000"})
      int depth;

      // same  = every price has scale 2 (9999.90, 10000.00): compareTo fast path
      // mixed = shortest form, as if parsed from "9999.9", "10000": scales differ
      @Param({"same", "mixed"})
      String scale;

      OrderBook book;
      Order bidAtTop;
      Order askHittingIt;

      @Setup
      public void setUp() {
          book = new OrderBook();
          for (int i = 1; i <= depth; i++) {
              book.add(new Order("BID", price(MID - i)));
              book.add(new Order("ASK", price(MID + i)));
          }
          bidAtTop = new Order("BID", price(MID));     // new best bid, doesn't cross
          askHittingIt = new Order("ASK", price(MID)); // trades with it: book is back where it started
      }

      @Benchmark
      public void insertAtTopThenTrade() {
          book.add(bidAtTop);
          book.add(askHittingIt);
      }

      @TearDown
      public void bookIsUnchanged() {
          if (book.getBestBid().compareTo(price(MID - 1)) != 0 || book.getBestAsk().compareTo(price(MID + 1)) != 0) {
              throw new IllegalStateException("benchmark changed the book");
          }
      }

      private BigDecimal price(long cents) {
          BigDecimal p = BigDecimal.valueOf(cents, 2);
          return scale.equals("same") ? p : new BigDecimal(p.stripTrailingZeros().toPlainString());
      }
  }
  ```
  Why it's built this way:
  - Each op adds a new best bid, then an ask that trades with it. The book ends up exactly where it started, so
    the depth stays at `depth` for the whole run. `@TearDown` fails the run if that stops being true.
  - All `Order` and `BigDecimal` objects are created in `@Setup`. You're measuring the book, not parsing.
  - `depth` shows how the cost grows with book size. `scale` tests BigDecimal's fast path: `compareTo` is a plain
    `long` compare only when both scales are equal.

- [ ] **Run the baseline** (about 5 min; laptop on power, nothing heavy running):
  ```sh
  mkdir -p bench-results   # JMH won't create it and fails with "Can not touch the result file"
  mvn -q test-compile exec:exec \
    -Dexec.args="-cp %classpath org.openjdk.jmh.Main bench.OrderBookBench -prof gc -rf json -rff bench-results/01-baseline.json"
  ```
  - `Score ± Error`: when two intervals overlap, there's no winner.
  - `gc.alloc.rate.norm` is the number of bytes allocated per op.
  - Keep every JSON file and name it after the change (`02-side-enum.json`, ...) so you can compare before/after.

- [ ] **Profile one configuration** to see where the time goes. Use a separate run and ignore its ns/op, because
  the profiler adds overhead:
  ```sh
  mvn -q test-compile exec:exec \
    -Dexec.args="-cp %classpath org.openjdk.jmh.Main bench.OrderBookBench -p depth=1000 -p scale=same -prof jfr:dir=target/jfr"
  jfr view --width 160 hot-methods        target/jfr/*depth-1000-scale-same/profile.jfr
  jfr view --width 160 allocation-by-site target/jfr/*depth-1000-scale-same/profile.jfr
  ```

- [ ] **Check these hypotheses against your numbers:**
  - **H1: cost grows with depth because every insert re-sorts the whole side.** Confirmed if, from depth 100 up,
    ns/op grows roughly in proportion to depth. `sort()` compares every element to find the one new order
    that's out of place.
  - **H2: the garbage comes from `List.sort`, not from BigDecimal.** The book never does BigDecimal arithmetic
    (only `compareTo`), so BigDecimal shouldn't allocate here. Confirmed if B/op is about 0 at depth 10, a few
    hundred bytes to about 1.3 KB at depth 100 and up (TimSort allocates temp arrays once a list has 32+
    elements), and `allocation-by-site` points at `TimSort`.
  - **H3: BigDecimal adds a constant cost per comparison.** Only the A/B below can measure it.
  - **H4: mixed scales are slower than equal scales.** Compare the `same` and `mixed` rows.
  - Trap: the profile puts `BigDecimal.compareTo` at the top (38% in the smoke run). On its own that doesn't
    mean "replace BigDecimal": `sort()` calls it about `depth` times per insert. H1 tells you how many
    comparisons there are; the A/B tells you what each one costs.

- [ ] **A/B: BigDecimal vs `long` prices, same structure.**
  - Copy `Order` + `OrderBook` into the `bench` package as `LongPriceOrderBook`, with `long price` in ticks
    (100.25 → 10025). Change nothing else: same `ArrayList`, same sort on every insert, same `remove(0)`.
  - Sort with `Comparator.comparingLong(...)`. `Comparator.comparing` on a `long` getter boxes on every
    comparison and makes `long` look slower than it is.
  - Copy `OrderBookBench` as `LongPriceOrderBookBench` without the `scale` param, and run both in one session
    (`bench` matches both classes):
    ```sh
    mvn -q test-compile exec:exec \
      -Dexec.args="-cp %classpath org.openjdk.jmh.Main bench -prof gc -rf json -rff bench-results/03-ab-long-vs-bigdecimal.json"
    ```
  - BigDecimal's share at a given depth = 1 − (long ns/op ÷ BigDecimal ns/op).
  - Delete the copy once you've decided.

- [ ] **Decide, using the target you wrote down:**
  - Target met: change nothing. You're done with performance for now.
  - Target missed and H1 confirmed: fix the structure before touching the price type. Replace "append +
    `sort()`" with a binary-search insert. Keep time priority by inserting *after* the last order with the same
    price (`Collections.binarySearch` doesn't guarantee which duplicate it finds). Then re-run the baseline and
    the A/B: once each insert does about log(depth) comparisons instead of about depth, the old A/B numbers no
    longer apply.
  - Switch BigDecimal to `long` ticks only if, after that, the A/B gap at your target depth is bigger than the
    error bars and bigger than a threshold you pick *before* looking.
  - `mixed` clearly slower than `same`, and your real input has mixed scales (for example, prices parsed from
    text)? Normalize the scale in the `Order` constructor (`price.setScale(2)` for a 0.01 tick; it also throws on
    off-tick prices like `100.005`). That keeps BigDecimal.
  - Before either price change: the tests assert with `assertEquals(new BigDecimal("100"), ...)`, which uses
    `equals`, and `100` ≠ `100.00`. Switch them to a `compareTo`-based helper first, or they fail even though the
    book behaves correctly.

### Smoke run, for reference only

Run in a scratch copy on 2026-11-27 with 1 fork and 3 × 1 s iterations. That's too short to decide on (one row's
error is bigger than its score). Use it to sanity-check your own run.

| depth  | BigDecimal, same scale | BigDecimal, mixed scale | long    | allocated per op (all three) |
|-------:|-----------------------:|------------------------:|--------:|-----------------------------:|
| 10     | 34 ns                  | 78 ns                   | 26 ns   | 0 B (mixed: 32 B)            |
| 100    | 195 ns                 | 361 ns                  | 140 ns  | 392 B                        |
| 1,000  | 1.6 µs                 | 3.2 µs                  | 1.1 µs  | 1,232 B                      |
| 10,000 | 20 µs (± 31 µs)        | 35 µs                   | 11.5 µs | 1,344 B                      |

- JFR at depth 1,000, same scale: `BigDecimal.compareTo` 38%, `TimSort.countRunAndMakeAscending` 25%, the
  `Order::getPrice` lambda 22%, `Order.getPrice` 10%. About 97% of the samples are inside `sort()`'s comparison
  loop. About 99% of allocations come from `TimSort`.
- 32 B per op are the two comparator objects that `Comparator.comparing(...).reversed()` creates on every insert.
  Moving them into `static final` constants removed those 32 B (depth 100: 392 → 360 B) but didn't change ns/op
  beyond the noise. Less allocation doesn't automatically mean faster.

## Not doing yet (no evidence it's needed)

- Thread safety: one thread owns the book. Revisit if something calls it concurrently.
- Object pools, primitive collections, GC tuning: only if `-prof gc` still shows meaningful allocation after the
  structure question is settled.
- `remove(0)` shifting the whole list: it didn't show up in the profile at depth 1,000. Re-profile after the sort fix.
