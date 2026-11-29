# TODO

Review of `ExchangeEngine` / `ExchangeConsumer` / `ExchangeStats` on 2026-11-29. All 120 tests pass.

- Correctness items: write the failing test first, then fix.
- Design items: decide before the per-event work becomes real (for example, your order book).
- Performance items: change nothing until a benchmark shows it's needed.

"Reproduced" means it was run against an unmodified copy of this code in a scratch directory. Nothing in this
project was changed except adding this file.

Keep `processesEveryEventExactlyOnce` as it is. Swapping the atomics in `ExchangeStats` for plain `int`/`long` fields
made 97 of 100 repetitions fail, and `volatile` fields did the same: `volatile` makes each read and each write
visible to other threads, but `++` is a read and then a write, so increments still get lost.

## 1. Fix now (test-first)

- [ ] **`processEvents` works once per engine. The second batch is never processed, and the third call hangs.**
  Reproduced on the current code:
  ```java
  ExchangeEngine engine = new ExchangeEngine(4);
  engine.processEvents(IntStream.rangeClosed(1, 10_000).boxed().toList()); // processed = 10,000
  engine.processEvents(IntStream.rangeClosed(1, 10_000).boxed().toList()); // processed = 10,000: the batch sat in the queue
  engine.processEvents(List.of(1, 2, 3));                                  // never returns: stuck in ArrayBlockingQueue.put
  ```
  Why: the first call leaves 4 finished threads in `consumers`, so later calls start none, and `join()` on a
  finished thread returns at once. The second call also swaps in a new queue that no consumer ever reads. The third
  call finds that queue full, keeps it (it isn't empty), and `put()` waits for space forever.
  Test: two batches on one engine, then `assertEquals(20_000, stats.getProcessed())` and
  `assertEquals(100_010_000L, stats.getTotal())`. Put `@Timeout` on every test that calls the engine more than once:
  before the fix, a third call hangs instead of failing.
  Fix direction: the queue and the consumers belong to one call. Make them locals of `processEvents` instead of
  fields, so nothing carries over to the next call.

- [ ] **A failure inside a consumer is printed and lost: `processEvents` returns normally with events missing.**
  Reproduced with 1 consumer, after swapping (by reflection) the per-event work for one that throws on event 5,000:
  `processEvents` returned normally with `processed = 4,999`. Half the batch never ran, and the only trace was
  `Exception in thread "Thread-1"` on stderr. A plain `Thread` hands an uncaught exception to the default handler,
  which prints it, and `join()` doesn't rethrow it.
  Nothing in `ExchangeStats.processEvent` can throw today, so this bites once the work is real.
  - To test it without reflection, make the per-event work a constructor argument (a `Consumer<Integer>`, or your own
    interface), with `ExchangeStats` as one implementation. You'll reuse this for the order test in §2 and the
    experiment in §3.
  - Test: a handler that throws on event 5,000, then `assertThrows(...)` around `processEvents`.
  - Fix direction, two options: catch in the consumer, keep the first failure, and rethrow it from `processEvents`
    after the joins. Or run the consumers on an `ExecutorService` and call `Future.get()`, which rethrows the
    failure wrapped in an `ExecutionException`.

- [ ] **A `null` in the batch throws halfway through and leaves the engine broken.**
  Reproduced on the current code:
  ```java
  engine.processEvents(Arrays.asList(1, null, 3)); // NullPointerException, after 1 was already queued
  engine.processEvents(List.of(4, 5));             // processed = 3, total = 10: the 1 from the failed batch leaked in
  // with List.of(4, 5, 6) instead, the second call never returns: the leftover 1 takes the slot the 6 needs
  ```
  The first item's fix stops the leak. Also make a bad batch change nothing: check every element before queueing any.
  Test: `assertThrows(NullPointerException.class, ...)`, then a good batch on the same engine counts only itself.
  Trap: don't check with `events.contains(null)`. On a `List.of(...)` list it throws `NullPointerException` even
  when no element is null (checked).

- [ ] **`new ExchangeEngine(0)` silently processes nothing. `new ExchangeEngine(-1)` fails only by accident.**
  Reproduced: with 0 consumers, 100 events go in, `processEvents` returns normally, and `processed = 0`. With -1, the
  constructor throws `IllegalArgumentException: Illegal Capacity: -1`. That comes from `new ArrayList<>(-1)`, not
  from a check of yours.
  Test: `assertThrows(IllegalArgumentException.class, () -> new ExchangeEngine(0))`, and the same for -1.

- [ ] **An empty batch throws `IllegalArgumentException`.**
  `processEvents(List.of())` calls `new ArrayBlockingQueue<>(0)`, and a queue's capacity must be at least 1.
  Decide what an empty batch means (most likely: nothing to do, return) and test that.
  The root cause, a queue sized to the batch, goes away in §2.

- [ ] **`processEvent(Integer)` is public, but on a new engine it throws `NullPointerException`.**
  `this.queue` is `null` until `processEvents` runs. The method also only queues; it doesn't process. Make it private
  (or inline it). A public one-event method belongs on the long-lived engine in §2.

- [ ] Small cleanups:
  - Make the fields `final`. `queue` and `consumers` become locals with the first item's fix.
  - Rename `consumersCapacity` to `consumerCount`: it's a count, not a capacity.
  - Delete `App.java` (archetype `Hello World!`) and the `FIXME` `<url>` in `pom.xml`.

## 2. Design: decide before the work becomes real

The engine sums integers, and for a sum any design works. Before it drives something like your order book, settle
these. Each changes more code than §1, so do §1 first: its tests keep you honest while you restructure.

- [ ] **Consumers stop the first time the queue is empty, so the engine only accepts a batch it already holds in full.**
  `poll()` returns `null` both for "nothing yet" and for "nothing ever again", and a consumer can't tell which.
  That's why `processEvents` fills the queue before starting anyone (`// NOTE: Fill the queue first`). What that
  costs, measured:
  - The queue must hold the whole batch: 1,000,000 events allocate a 4 MB array per call. A bounded queue exists to
    make a fast producer wait (backpressure); this one never can.
  - Producing and consuming never overlap: consumers start after the last `put`.
  - Every call starts and joins its threads, about 25 µs per consumer (§3, H2). At 100 events, 4 consumers take
    102 µs for work that takes 0.18 µs on the calling thread.
  - The work is split unevenly: consumers start one at a time, and the first one drains the queue before the rest
    are up. In 10 runs with 4 consumers and 10,000 events, one consumer did 97% or more of the events in 3 runs,
    and one of the 4 did nothing in 5 runs.

  The usual shape: start the consumers once, let them block on `take()`, and stop them with a signal. Decide:
  - How a consumer learns the input is over: one "poison pill" event per consumer, or an interrupt. A pill needs a
    value that can't be a real event. That's awkward with `Integer`, and one more reason to give events their own
    type.
  - What a caller waits for: "this batch is done" or "the engine has stopped". A `close()` that sends the pills and
    joins makes the engine `AutoCloseable`, so tests can use try-with-resources.
  - The queue's capacity, now independent of any batch, and what a producer does when the queue is full: wait, or
    reject.
  - Thread names (`consumer-0`, ...). Thread dumps and profilers show them, and `Thread-1` says nothing.

  New tests: consumers started before the first event still see every event; a batch larger than the queue's
  capacity completes; `close()` returns with every event processed.

- [ ] **Several consumers on one queue don't keep events in order.**
  Measured: 4 consumers, 10,000 events, 20 runs. In 18 of them some event was processed before an earlier one (on
  average, 95 events per run were processed before the event queued just ahead of them). A sum doesn't care. An
  order book does: "cancel order 7" handled before "new order 7" cancels nothing and leaves order 7 resting, and two
  bids at the same price lose their time priority.
  Your `OrderBook` is also single-owner by design ("one thread owns the book" in `orderbook/TODO.md`).
  The usual answer is to partition by key, for example by instrument. Every event for one key goes to the same
  queue and the same consumer, so each key stays in order and different keys still run in parallel. That needs
  events that carry a key, so `Integer` has to become an event type.
  Test (needs the injectable work from §1): a handler that records the order in which each key's events arrive.
  Assert that every key's events come out in the order they went in.

- [ ] **Know the limits of `ExchangeStats` before anything reads it while consumers run.**
  - `processed` and `total` are two separate atomics. A reader between the two updates sees an event counted in
    `processed` that isn't in `total` yet. Not a bug today: you read only after `join()`, which makes everything the
    consumers wrote visible. It becomes one with live monitoring (say, a thread printing stats every second).
    Options then: update both under one lock, or publish an immutable snapshot (a `record`) through an
    `AtomicReference`.
  - `processed` is an `int`. At the 1-consumer rate from §3 (1,000,000 events in 13.5 ms, about 74 million per
    second), it overflows after about 30 seconds of continuous running. Irrelevant for batches, a bug for a
    long-running engine. Make it a `long`.

## 3. Performance: measure first

- [ ] **Write down your target first.** For example: "a batch of ___ events in at most ___ µs", or "___ events/s
  sustained". Without a target, the numbers below are just your baseline.

- [ ] **Add JMH to `pom.xml`.** The block in `orderbook/TODO.md` §2 works here unchanged (checked: `mvn test` still
  runs only the 120 real tests).

- [ ] **Add the benchmark** at `src/test/java/com/irayspace/bench/ExchangeEngineBench.java`:
  ```java
  package com.irayspace.bench;

  import java.util.List;
  import java.util.concurrent.TimeUnit;
  import java.util.stream.IntStream;

  import org.openjdk.jmh.annotations.*;

  import com.irayspace.ExchangeEngine;
  import com.irayspace.ExchangeStats;

  @BenchmarkMode(Mode.AverageTime)
  @OutputTimeUnit(TimeUnit.MICROSECONDS)
  @Warmup(iterations = 5, time = 1)
  @Measurement(iterations = 5, time = 1)
  @Fork(3)
  public class ExchangeEngineBench {

      // A @Param only applies to the benchmarks that use its @State,
      // so sameThread runs once per batch size, not once per consumer count too.

      @State(Scope.Benchmark)
      public static class Batch {
          @Param({"100", "10000", "1000000"})
          int events;

          List<Integer> list;

          @Setup
          public void setUp() {
              list = IntStream.rangeClosed(1, events).boxed().toList();
          }
      }

      @State(Scope.Benchmark)
      public static class Engine {
          @Param({"1", "2", "4", "8"})
          int consumers;
      }

      /** Baseline: the same work on the calling thread. No queue, no threads, no contention. */
      @Benchmark
      public ExchangeStats sameThread(Batch batch) {
          ExchangeStats stats = new ExchangeStats();
          for (Integer event : batch.list) {
              stats.processEvent(event);
          }
          return stats;
      }

      @Benchmark
      public ExchangeStats engine(Batch batch, Engine cfg) throws InterruptedException {
          ExchangeEngine engine = new ExchangeEngine(cfg.consumers); // a new engine each time: processEvents works once per engine
          engine.processEvents(batch.list);
          ExchangeStats stats = engine.getStats();
          if (stats.getProcessed() != batch.events) {
              throw new IllegalStateException("lost events: " + stats.getProcessed() + " of " + batch.events);
          }
          return stats;
      }
  }
  ```
  Why it's built this way:
  - `sameThread` is the floor. The gap between it and `engine` is what the queue and the threads cost.
  - A new engine per call, because `processEvents` works once per engine (§1). That puts thread start and join
    inside the measurement, which is the real cost of today's design.
  - The `if` makes the run fail loudly if events go missing. It costs nothing next to the batch.
  - Returning `stats` keeps the JIT from deleting the work as unused.

- [ ] **Run the baseline** (about 9 min; laptop on power, nothing heavy running):
  ```sh
  mkdir -p bench-results   # JMH won't create it
  mvn -q test-compile exec:exec \
    -Dexec.args="-cp %classpath org.openjdk.jmh.Main ExchangeEngineBench -prof gc -rf json -rff bench-results/01-baseline.json"
  ```
  This M3 Pro has 5 performance cores and 6 efficiency cores. With more than 5 busy threads, some have to run on an
  efficiency core or wait for a performance core, so the 8-consumer rows don't measure the same hardware as the rest.

- [ ] **Check these hypotheses against your numbers:**
  - **H1: for this work, the engine is slower than the calling thread at every batch size and consumer count.**
    The work per event is two uncontended atomic adds, about 2 ns. Passing an event through a locked queue to
    another thread costs more than that.
  - **H2: each consumer adds a fixed cost per call: starting and joining its thread.** Confirmed if, at 100 events,
    every added consumer adds about the same time. Long-lived consumers (§2) pay it once instead of on every call.
  - **H3: more consumers don't help, because every `poll()` takes the queue's single lock.** `ArrayBlockingQueue`
    guards `put` and `poll` with one `ReentrantLock`, so consumers take turns. Confirmed if, at 1,000,000 events
    (where thread start no longer matters), 2, 4 and 8 consumers aren't faster than 1.
  - **H4: about 80% of the bytes allocated per call are `Integer`s that the loop creates again.**
    `for (int event : events)` unboxes each event, and calling `processEvent(Integer)` boxes it again.
    `Integer.valueOf` reuses objects only for -128..127, so every event above 127 becomes a new 16-byte object.
    Confirmed if B/op ≈ 16 × (events − 127) + 4 × events (the queue's array) + under 1 KB.
    A/B: make the loop variable an `Integer` and re-run. Whether the time also drops is a separate question.
  - **H5: 2 consumers is the worst case, worse than 3 or 4.** Smoke, 10,000 events: 157 µs with 1 consumer,
    782 ± 41 with 2, 224 with 3, 237 with 4. Explain it before you trust any consumer count. Two leads, neither
    verified:
    - `-prof gc`: 2 consumers allocate 40–55 KB more per call than 1 consumer; 3 or 4 allocate about 2 KB more. A
      consumer probably allocates nothing except the 32-byte node the lock creates when a thread has to queue for
      it. If so, that's 1,300–1,700 waits per call with 2 consumers and about 60 with 3 or 4.
    - Who did the work (10,000 events, 10 runs per setting): with 2 consumers the smaller share was 35–49% in every
      run, so both worked the whole time. With 4, one consumer did 3% or less in 14 of 20 runs. So 3 and 4 may be
      faster partly because fewer of their threads actually run at the same time.
    JFR's sampled `allocation-by-site` didn't show the lock nodes in my run. Recording which thread processed each
    event costs one array write per event and is enough for the second lead.

- [ ] **Experiment: at what per-event cost does concurrency start paying off?** Needs the injectable work from §1.
  Use a handler that first burns CPU with JMH's `Blackhole.consumeCPU(tokens)` and then updates the stats, make
  `tokens` a `@Param`, and compare 1, 2 and 4 consumers against `sameThread` at each level. Find where 4 consumers
  start winning. A real order-book update costs much more than an atomic add, so this decides whether the engine is
  worth its threads. My numbers are in the last table below; run yours before you look.

- [ ] **Decide, using your target.** Target met: stop. Target missed: A/B one change at a time, with one JSON file
  per change (`02-...json`, ...):
  - Fewer trips through the lock: `drainTo(list, n)` takes up to n events per lock acquisition.
  - No queue at all for a batch you already hold: give each consumer its own slice of the list (`subList`). A queue
    is for events that arrive over time.
  - Contended counters: `LongAdder` instead of `AtomicLong`, or each consumer sums locally and adds its totals once
    at the end.

### Smoke runs, for reference only

Run in scratch copies on 2026-11-29 on this M3 Pro, with 1 to 3 forks and 3 to 5 × 1 s iterations. That's too short
to decide on: in some cells the error is bigger than the score. Use them to sanity-check your own run.

Time per call in µs, lower is better:

| events    | `sameThread` | 1 consumer   | 2 consumers        | 4 consumers    | 8 consumers     |
|----------:|-------------:|-------------:|-------------------:|---------------:|----------------:|
| 100       | 0.18         | 33           | 52                 | 102            | 204             |
| 10,000    | 19           | 157          | 782                | 237            | 271             |
| 1,000,000 | 2,014 ± 674  | 13,514 ± 389 | 68,666 ± 224,232   | 19,253 ± 3,499 | 20,153 ± 10,048 |

- 3 consumers, 10,000 events: 224 µs.
- Allocated per call with 1 consumer: 1,128 B, 198,753 B and 19,998,845 B for the three batch sizes. H4's formula is
  within 1 KB at every size.
- H4's A/B (loop variable `Integer`): 198,753 → 40,785 B at 10,000 events and 19,998,845 → 4,000,866 B at 1,000,000,
  so −80%. Time at 10,000: 154 ± 2 → 150 ± 2 µs. The intervals overlap, so no winner. Time at 1,000,000:
  13.5 → 12.0 ms (−11%), and the GCs during the measurement dropped from 193 to about 0. Less allocation bought
  time only once there was enough of it to keep the GC busy.

Work per event injected by reflection into an unmodified copy, 10,000 events, time per call:

| work per event      | `sameThread` | 1 consumer | 2 consumers | 4 consumers |
|---------------------|-------------:|-----------:|------------:|------------:|
| ~3 ns (`tokens` 0)  | 26 µs        | 150 µs     | 746 µs      | 221 µs      |
| ~130 ns (100)       | 1.28 ms      | 1.38 ms    | 1.30 ms     | 1.93 ms     |
| ~1.5 µs (1,000)     | 14.8 ms      | 14.9 ms    | 7.8 ms      | 4.3 ms      |
| ~15 µs (10,000)     | 150 ms       | 151 ms     | 78 ms       | 42 ms       |

"Work per event" is the `sameThread` time ÷ 10,000. 4 consumers lose at ~130 ns per event and win 3.4× at ~1.5 µs.
They never reach 4×: 3.6× at ~15 µs.

## 4. Housekeeping

- [ ] **The two timing tests measure the same thing.** Their bodies are identical. `...OptimizedAfterRepeatedRuns`
  is faster only because JUnit happens to run it last, after 70 batches have warmed up the JIT. JUnit's default
  method order is fixed, but deliberately not the order you wrote the methods in. Reproduced: in a full run its
  median was 186 µs against 318 µs; run alone, its median was 309 µs. The tests also assert nothing, and they add
  100 runs to every `mvn test`. Delete both once the JMH benchmark exists.
  To see the warmup curve properly, run JMH in single-shot mode, where every iteration is exactly one call, and
  read the `Iteration` lines (checked: 3,467 µs for the first call, about 316 µs by the 20th):
  ```sh
  mvn -q test-compile exec:exec \
    -Dexec.args="-cp %classpath org.openjdk.jmh.Main ExchangeEngineBench.engine -bm ss -wi 0 -i 200 -f 1 -p consumers=1 -p events=10000"
  ```

- [ ] **`jit.txt` is stale and would be committed.** It was written at 16:56, when `processEvents` compiled to 54 bytes
  of bytecode; it's 184 now (the sources changed between 23:00 and 23:19). The root `.gitignore` doesn't cover it,
  and `concurrent-engine/` isn't committed yet. Delete it and log under `target/` instead:
  `-Xlog:jit+compilation=debug:file=target/jit.txt`. `mvn clean` then removes it, and `.gitignore` already ignores
  `target`. From JMH: `-f 1 -jvmArgsAppend -Xlog:jit+compilation=debug:file=target/jit.txt`.
  (The `*.dumpstream` files in `target/surefire-reports` came from the earlier `-XX:+PrintCompilation` runs, which
  wrote to stdout. Logging to a file, as you do now, avoids them.)

- [ ] In the root `.gitignore`, `.class` matches only a file named exactly `.class`; `*.class` is what was meant.
  Harmless today, since class files live in `target/`.

- [ ] Pick one package: `com.irayspace` here, `com.irayspacii` in `orderbook`. Do it before one project uses the other.

- [ ] `.tool-versions` runs Java 21, but `pom.xml` compiles for 17. Java 21 adds `switch` over a sealed interface of
  event records, where the compiler checks that every event type is handled. That helps when `Integer` becomes an
  event type (§2). Set `maven.compiler.release` to 21 if you want it.

## Not doing yet (no evidence it's needed)

- Lock-free queues (JCTools), the LMAX Disruptor, busy-spinning consumers: the well-known next steps for exchange
  engines. Only once §3 shows the queue is the bottleneck at a load you care about.
- `@Contended` padding against false sharing, pinning threads to cores: same.
