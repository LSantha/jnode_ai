import java.lang.invoke.*;

public class PolyProbe {
    static int twice(int x) { return x * 2; }
    static int answer() { return 42; }
    static String greet(String s, int n) { return s + "-" + n; }

    public static void main(String[] args) throws Throwable {
        MethodHandles.Lookup lk = MethodHandles.lookup();
        MethodHandle twice = lk.findStatic(PolyProbe.class, "twice",
                MethodType.methodType(int.class, int.class));
        MethodHandle ans = lk.findStatic(PolyProbe.class, "answer",
                MethodType.methodType(int.class));
        MethodHandle greet = lk.findStatic(PolyProbe.class, "greet",
                MethodType.methodType(String.class, String.class, int.class));
        int r1 = (int) twice.invokeExact(21);
        System.out.println("POLY-EXACT-INT=" + r1);
        int r2 = (int) ans.invokeExact();
        System.out.println("POLY-EXACT-NONE=" + r2);
        String r3 = (String) greet.invokeExact("stage", 9);
        System.out.println("POLY-EXACT-MIX=" + r3);
        Object r4 = twice.invoke(10);
        System.out.println("POLY-LOOSE=" + r4);
        System.out.println("POLY-DONE");
    }
}
