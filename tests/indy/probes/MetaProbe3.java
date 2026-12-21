import java.lang.invoke.*;

public class MetaProbe3 {
    public interface IntUnaryOp { int apply(int x); }

    public static void main(String[] args) {
        try {
            System.out.println("STEP lookup"); System.out.flush();
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            MethodType samType = MethodType.methodType(int.class, int.class);
            System.out.println("STEP impl handle"); System.out.flush();
            MethodHandle impl = lookup.findStatic(MetaProbe3.class, "twice",
                    MethodType.methodType(int.class, int.class));
            System.out.println("STEP metafactory"); System.out.flush();
            CallSite site = LambdaMetafactory.metafactory(lookup, "apply",
                    MethodType.methodType(IntUnaryOp.class),
                    samType,
                    impl, samType);
            System.out.println("STEP got site: " + site); System.out.flush();
            IntUnaryOp op = (IntUnaryOp) site.getTarget().invokeWithArguments();
            System.out.println("STEP op=" + op); System.out.flush();
            System.out.println("METAFAC=" + op.apply(21));
            System.out.println("METAFAC-BRIDGE=" + applyViaBridge(op));
            System.out.println("PROBE-OK");
        } catch (Throwable t) {
            System.out.println("EX: " + t.getClass().getName() + ": " + t.getMessage());
            t.printStackTrace(System.out);
            System.out.println("END-OF-TRACE");
            System.out.flush();
        }
    }

    static double applyViaBridge(IntUnaryOp op) {
        return op.apply(41) / 2.0;
    }

    static int twice(int x) { return x * 2; }
}
