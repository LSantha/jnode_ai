import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class StreamProbe {
    public static void main(String[] args) {
        System.out.println("STREAM-START"); System.out.flush();
        List<String> l = new ArrayList<String>();
        l.add("b"); l.add("a"); l.add("c");
        List<String> sorted = l.stream().sorted().collect(Collectors.toList());
        System.out.println("STREAM-SORTED=" + sorted); System.out.flush();
        int sum = IntStream.rangeClosed(1, 10).filter(i -> i % 2 == 0).map(i -> i * i).sum();
        System.out.println("STREAM-SUM=" + sum); System.out.flush();
        long count = l.stream().map(String::toUpperCase).count();
        System.out.println("STREAM-COUNT=" + count); System.out.flush();
        Optional<String> first = l.stream().filter(s -> s.compareTo("b") > 0).findFirst();
        System.out.println("STREAM-FIND=" + first.orElse("none")); System.out.flush();
        String joined = l.stream().collect(Collectors.joining(","));
        System.out.println("STREAM-JOIN=" + joined); System.out.flush();
        Map<Boolean, List<Integer>> parts = IntStream.rangeClosed(1, 6).boxed()
            .collect(Collectors.partitioningBy(i -> i % 2 == 0));
        System.out.println("STREAM-PART=" + parts); System.out.flush();
        int[] arr = {5, 3, 1};
        Arrays.sort(arr);
        System.out.println("ARRAYS-SORT=" + Arrays.toString(arr)); System.out.flush();
        int[] arr2 = {5, 3, 1, 4};
        Arrays.parallelSort(arr2);
        System.out.println("ARRAYS-PSORT=" + Arrays.toString(arr2)); System.out.flush();
        String s = String.join("-", "a", "b", "c");
        System.out.println("STRING-JOIN=" + s); System.out.flush();
        System.out.println("STREAM-DONE"); System.out.flush();
    }
}
