import java.lang.invoke.*;

public class MetaProbe {
    public interface IntUnaryOp { int apply(int x); }

    public static void main(String[] args) throws Throwable {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        MethodType samType = MethodType.methodType(int.class, int.class);
        MethodHandle impl = lookup.findStatic(MetaProbe.class, "twice",
                MethodType.methodType(int.class, int.class));
        CallSite site = LambdaMetafactory.metafactory(lookup, "apply",
                MethodType.methodType(IntUnaryOp.class),
                samType, impl, samType);
        IntUnaryOp op = (IntUnaryOp) site.getTarget().invokeWithArguments();
        System.out.println("METAFAC=" + op.apply(21));
    }

    static int twice(int x) { return x * 2; }
}
