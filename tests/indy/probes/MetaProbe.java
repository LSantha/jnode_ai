import java.lang.invoke.*;

public class MetaProbe {
    public interface IntUnaryOp { int apply(int x); }

    static Object invokeExact0(MethodHandle h, Object... args) throws Throwable {
        return h.invokeExact(args);
    }

    public static void main(String[] args) throws Throwable {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        MethodType samType = MethodType.methodType(int.class, int.class);
        MethodHandle impl = lookup.findStatic(MetaProbe.class, "twice",
                MethodType.methodType(int.class, int.class));
        CallSite site = LambdaMetafactory.metafactory(lookup, "apply",
                MethodType.methodType(IntUnaryOp.class),
                MethodType.methodType(Object.class, Object.class),
                impl, samType);
        IntUnaryOp op = (IntUnaryOp) invokeExact0(site.getTarget());
        System.out.println("METAFAC=" + op.apply(21));
    }

    static int twice(int x) { return x * 2; }
}
