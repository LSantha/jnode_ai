import java.lang.invoke.*;

public class HandleProbe {
    public int counter;
    public HandleProbe(int c) { this.counter = c; }
    public static int foo() { return 42; }
    public static int plus(int a, int b) { return a + b; }
    public String greet(String who) { return "hello " + who + "/" + counter; }
    public static String banner(String s, int n) { return s + "-" + n; }

    // JNode cannot link signature-polymorphic call sites in user code; invoke
    // through the erased Object[] form instead.
    static Object invoke(MethodHandle h, Object... args) throws Throwable {
        return h.invokeExact(args);
    }

    static Object invokeLoose(MethodHandle h, Object... args) throws Throwable {
        return h.invoke(args);
    }

    public static void main(String[] args) throws Throwable {
        System.out.println("PROBE-START");
        System.out.flush();
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        System.out.println("LOOKUP=" + lookup.lookupClass().getName());
        System.out.flush();

        step("findStatic-foo");
        try {
            MethodHandle mh = lookup.findStatic(HandleProbe.class, "foo",
                    MethodType.methodType(int.class));
            System.out.println("FOO-HANDLE=" + mh);
            System.out.println("FOO=" + (Integer) invoke(mh));
        } catch (Throwable t) {
            System.out.println("FOO-FAIL: " + t);
            t.printStackTrace(System.out);
        }
        System.out.flush();

        step("findStatic-plus");
        try {
            MethodHandle mh = lookup.findStatic(HandleProbe.class, "plus",
                    MethodType.methodType(int.class, int.class, int.class));
            System.out.println("PLUS=" + (Integer) invoke(mh, 2, 40));
        } catch (Throwable t) {
            System.out.println("PLUS-FAIL: " + t);
            t.printStackTrace(System.out);
        }
        System.out.flush();

        step("findVirtual-greet");
        try {
            MethodHandle mh = lookup.findVirtual(HandleProbe.class, "greet",
                    MethodType.methodType(String.class, String.class));
            System.out.println("GREET=" + (String) invoke(mh, new HandleProbe(7), "openjdk"));
        } catch (Throwable t) {
            System.out.println("GREET-FAIL: " + t);
            t.printStackTrace(System.out);
        }
        System.out.flush();

        step("invoke-banner");
        try {
            MethodHandle mh = lookup.findStatic(HandleProbe.class, "banner",
                    MethodType.methodType(String.class, String.class, int.class));
            System.out.println("BANNER=" + (String) invokeLoose(mh, "stage", 9));
        } catch (Throwable t) {
            System.out.println("BANNER-FAIL: " + t);
            t.printStackTrace(System.out);
        }
        System.out.flush();

        step("callsite");
        try {
            MutableCallSite site = new MutableCallSite(MethodType.methodType(int.class));
            MethodHandle mh = lookup.findStatic(HandleProbe.class, "foo",
                    MethodType.methodType(int.class));
            site.setTarget(mh);
            System.out.println("SITE=" + (Integer) invoke(site.getTarget()));
        } catch (Throwable t) {
            System.out.println("SITE-FAIL: " + t);
            t.printStackTrace(System.out);
        }
        System.out.flush();

        step("wrongtype");
        try {
            MethodHandle bad = lookup.findStatic(HandleProbe.class, "foo",
                    MethodType.methodType(String.class));
            System.out.println("WRONGTYPE-UNEXPECTED: " + bad);
        } catch (NoSuchMethodException e) {
            System.out.println("WRONGTYPE-OK: " + e);
        } catch (NoSuchMethodError e) {
            System.out.println("WRONGTYPE-OK-ERROR: " + e);
        } catch (Throwable t) {
            System.out.println("WRONGTYPE-OTHER: " + t);
            t.printStackTrace(System.out);
        }
        System.out.flush();

        step("bindTo");
        try {
            MethodHandle mh = lookup.findVirtual(HandleProbe.class, "greet",
                    MethodType.methodType(String.class, String.class));
            MethodHandle bound = mh.bindTo(new HandleProbe(99));
            System.out.println("BOUND=" + (String) invoke(bound, "bind"));
        } catch (Throwable t) {
            System.out.println("BOUND-FAIL: " + t);
            t.printStackTrace(System.out);
        }
        System.out.flush();

        System.out.println("DONE");
        System.out.flush();
    }

    static void step(String name) {
        System.out.println("STEP " + name);
        System.out.flush();
    }
}
