// Void-returning SAM to exercise the void branch of the indy trampoline.
public class IndyVoidProbe {
    public interface Sink { void accept(int x); }

    public static void main(String[] args) {
        System.out.println("VOID-START"); System.out.flush();
        int[] acc = new int[1];
        Sink s = v -> acc[0] += v;
        s.accept(40);
        s.accept(2);
        System.out.println("VOID-RESULT=" + acc[0]); System.out.flush();

        // capture a String (reference capture) too
        String suffix = " world";
        Sink2 t = msg -> System.out.println("SINK:" + msg + suffix);
        t.accept("hello");
        System.out.println("VOID-DONE"); System.out.flush();
    }

    public interface Sink2 { void accept(String x); }
}
