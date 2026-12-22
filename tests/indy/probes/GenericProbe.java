// Erased/generic SAM through a real javac invokedynamic site: javac emits
// altMetafactory with bridge types, exercising bridge generation + erasure.
public class GenericProbe {
    public interface Fn<T> { T apply(T t); }

    public static void main(String[] args) {
        System.out.println("GEN-START"); System.out.flush();
        Fn<String> f = s -> s + "!";
        System.out.println("GEN-1=" + f.apply("hi")); System.out.flush();
        Fn<Integer> g = x -> x * 2;
        System.out.println("GEN-2=" + g.apply(21)); System.out.flush();
        System.out.println("GEN-DONE"); System.out.flush();
    }
}
