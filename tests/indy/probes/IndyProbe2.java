// Compiled on the host with javac (any source level >= 8). Uses ONLY
// JNode-resident APIs: no java.util.function, no streams - just plain
// interfaces, like any hand-written SAM type.
public class IndyProbe2 {
    public interface IntOp { int apply(int x); }
    public interface LongOp { long apply(long x); }
    public interface Int2 { int apply(int a, int b); }

    static int twice(int x) { return x * 2; }
    static long twiceLong(long x) { return x * 2; }

    public static void main(String[] args) {
        System.out.println("INDY-START"); System.out.flush();

        // 1) non-capturing lambda, int -> int
        IntOp d = x -> x * 3;
        System.out.println("INDY-1=" + d.apply(14)); System.out.flush();

        // 2) static method reference
        IntOp m = IndyProbe2::twice;
        System.out.println("INDY-2=" + m.apply(21)); System.out.flush();

        // 3) capturing lambda: capture an int
        int factor = 6;
        IntOp c = x -> x + factor;
        System.out.println("INDY-3=" + c.apply(36)); System.out.flush();

        // 4) long in, long out, non-capturing
        LongOp l = x -> x * 2;
        System.out.println("INDY-4=" + l.apply(21L)); System.out.flush();

        // 5) static method reference to long method
        LongOp l2 = IndyProbe2::twiceLong;
        System.out.println("INDY-5=" + l2.apply(21L)); System.out.flush();

        // 6) two-argument lambda
        Int2 plus = (a, b) -> a + b;
        System.out.println("INDY-6=" + plus.apply(40, 2)); System.out.flush();

        // 7) repeated calls on the same site (exercises the cached CallSite)
        int acc = 0;
        for (int i = 1; i <= 100; i++) {
            IntOp inc = x -> x + 1;
            acc += inc.apply(i);
        }
        System.out.println("INDY-7=" + acc); System.out.flush();

        System.out.println("INDY-DONE"); System.out.flush();
    }
}
