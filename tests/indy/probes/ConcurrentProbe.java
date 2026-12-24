import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.StampedLock;

/**
 * Exercises the Java 8 java.util.concurrent additions: CompletableFuture
 * (composition + exceptional completion), the adder/accumulator family,
 * ConcurrentHashMap's compute/merge, ConcurrentLinkedDeque, StampedLock and
 * the atomic update-and-get methods.
 */
public class ConcurrentProbe {
    public static void main(String[] args) throws Exception {
        CompletableFuture<String> f = CompletableFuture.supplyAsync(() -> "a")
            .thenApply(s -> s + "b")
            .thenCompose(s -> CompletableFuture.completedFuture(s + "c"));
        System.out.println("CF=" + f.get(10, TimeUnit.SECONDS));
        System.out.flush();

        CompletableFuture<Integer> fail = CompletableFuture.<Integer>supplyAsync(() -> {
            throw new RuntimeException("x");
        }).exceptionally(ex -> 42);
        System.out.println("CF-EX=" + fail.get(10, TimeUnit.SECONDS));
        System.out.flush();

        CompletableFuture<Void> all = CompletableFuture.allOf(
            CompletableFuture.completedFuture(1), CompletableFuture.completedFuture(2));
        all.get(10, TimeUnit.SECONDS);
        System.out.println("CF-ALL=ok");
        System.out.flush();

        LongAdder la = new LongAdder();
        la.add(5);
        la.increment();
        System.out.println("ADDER=" + la.sum());
        System.out.flush();

        LongAccumulator acc = new LongAccumulator((x, y) -> x + y, 0L);
        acc.accumulate(10);
        acc.accumulate(5);
        System.out.println("ACC=" + acc.get());
        System.out.flush();

        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<String, Integer>();
        map.computeIfAbsent("k", k -> 1);
        map.merge("k", 2, Integer::sum);
        System.out.println("CHM=" + map.get("k"));
        System.out.flush();

        ConcurrentLinkedDeque<Integer> dq = new ConcurrentLinkedDeque<Integer>();
        dq.addFirst(1);
        dq.addLast(2);
        System.out.println("DEQUE=" + dq.size());
        System.out.flush();

        StampedLock sl = new StampedLock();
        long w = sl.writeLock();
        try {
            System.out.println("STAMP=" + ((w & (1L << 63)) == 0));
        } finally {
            sl.unlockWrite(w);
        }
        System.out.flush();

        AtomicInteger ai = new AtomicInteger(1);
        System.out.println("ATOMIC=" + ai.updateAndGet(x -> x + 1));
        System.out.flush();

        System.out.println("CONC-DONE");
        System.out.flush();
    }
}
