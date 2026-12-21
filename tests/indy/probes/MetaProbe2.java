import java.lang.invoke.*;

public class MetaProbe2 {
    public interface IntUnaryOp { int apply(int x); }

    static Object invokeExact0(MethodHandle h, Object... args) throws Throwable {
        return h.invokeExact(args);
    }

    public static void main(String[] args) {
        try {
            System.out.println("STEP lookup"); System.out.flush();
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            MethodType samType = MethodType.methodType(int.class, int.class);
            System.out.println("STEP impl handle"); System.out.flush();
            MethodHandle impl = lookup.findStatic(MetaProbe2.class, "twice",
                    MethodType.methodType(int.class, int.class));
            System.out.println("STEP metafactory"); System.out.flush();
            CallSite site = LambdaMetafactory.metafactory(lookup, "apply",
                    MethodType.methodType(IntUnaryOp.class),
                    MethodType.methodType(Object.class, Object.class),
                    impl, samType);
            System.out.println("STEP got site: " + site); System.out.flush();
            IntUnaryOp op = (IntUnaryOp) invokeExact0(site.getTarget());
            System.out.println("STEP op=" + op); System.out.flush();
            System.out.println("METAFAC=" + op.apply(21));
        } catch (Throwable t) {
            System.out.println("EX: " + t.getClass().getName() + ": " + t.getMessage());
            System.out.flush();
            t.printStackTrace(System.out);
            System.out.println("END-OF-TRACE");
            System.out.flush();
        }
    }

    static int twice(int x) { return x * 2; }
}
