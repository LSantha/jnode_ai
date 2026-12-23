public class DefaultProbe {
    interface Greeter {
        String hello();
        default String greet() { return "hi:" + hello(); }
        static String kind() { return "greeter"; }
    }
    static class Impl implements Greeter {
        public String hello() { return "bob"; }
        public String greet() { return Greeter.super.greet() + "!"; }
    }
    static class Impl2 implements Greeter {
        public String hello() { return "ann"; }
        public String greet() { return "override:" + hello(); }
    }
    static class Pure implements Greeter {
        public String hello() { return "pure"; }
    }
    interface A { default String who() { return "A"; } }
    interface B { default String who() { return "B"; } }
    static class Both implements A {
        public String who() { return A.super.who() + "+C"; }
    }
    public static void main(String[] args) {
        Greeter g = new Impl();
        System.out.println("DEF-METHOD=" + new Impl2().greet());
        System.out.println("DEF-STATIC=" + Greeter.kind());
        System.out.println("DEF-OVERRIDE=" + new Impl2().greet());
        System.out.println("DEF-SUPER=" + new Impl().greet());
        System.out.println("DEF-DIAMOND=" + new Both().who());
        System.out.println("DEF-PURE=" + new Pure().greet());
        System.out.println("DEF-DONE");
    }
}
