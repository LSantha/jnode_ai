import java.util.Base64;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

public class Java8Probe {
    static String shout(String s) { return s.toUpperCase(); }

    public static void main(String[] args) {
        System.out.println("J8-START"); System.out.flush();
        Function<String, Integer> len = String::length;
        Function<String, String> up = Java8Probe::shout;
        System.out.println("J8-FUNC=" + len.apply("abcd") + "/" + up.apply("jno"));
        Predicate<String> nonEmpty = s -> !s.isEmpty();
        Function<String, String> composed = up.compose(len.andThen(i -> "n=" + i));
        System.out.println("J8-COMPOSE=" + composed.apply("abcd") + "/" + nonEmpty.test("x"));
        Optional<String> present = Optional.of("hi");
        Optional<String> empty = Optional.empty();
        System.out.println("J8-OPT=" + present.map(String::length).orElse(-1)
            + "/" + empty.orElse("none") + "/" + present.isPresent());
        String encoded = Base64.getEncoder().encodeToString("jnode".getBytes());
        String decoded = new String(Base64.getDecoder().decode(encoded));
        System.out.println("J8-B64=" + encoded + "/" + decoded);
        System.out.println("J8-DONE"); System.out.flush();
    }
}
