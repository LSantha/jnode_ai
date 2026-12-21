// Stress: lambdas in hot loops + exceptions through the indy/lambda path.
public class LambdaStress {
    public interface CompareInt { int compare(int a, int b); }
    public interface IntOp { int apply(int x); }

    static int bubbleSort(int[] a, CompareInt cmp) {
        int swaps = 0;
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j + 1 < a.length; j++) {
                if (cmp.compare(a[j], a[j + 1]) > 0) {
                    int t = a[j]; a[j] = a[j + 1]; a[j + 1] = t; swaps++;
                }
            }
        }
        return swaps;
    }

    public static void main(String[] args) {
        System.out.println("STRESS-START"); System.out.flush();

        int[] data = {5, 3, 8, 1, 9, 2, 7};
        int swaps = bubbleSort(data, (a, b) -> a - b);
        StringBuilder sb = new StringBuilder();
        for (int v : data) sb.append(v).append(',');
        System.out.println("SORT=" + sb + " swaps=" + swaps); System.out.flush();

        int[] data2 = {5, 3, 8, 1, 9, 2, 7};
        int desc = -1; // captured
        int swaps2 = bubbleSort(data2, (a, b) -> desc * (a - b));
        StringBuilder sb2 = new StringBuilder();
        for (int v : data2) sb2.append(v).append(',');
        System.out.println("RSORT=" + sb2 + " swaps=" + swaps2); System.out.flush();

        // exception through the indy/lambda path
        try {
            IntOp boom = x -> { if (x == 42) throw new IllegalStateException("boom-" + x); return x; };
            boom.apply(1);
            boom.apply(42);
            System.out.println("NO-EXCEPTION?!");
        } catch (IllegalStateException e) {
            System.out.println("CAUGHT=" + e.getMessage());
            e.printStackTrace(System.out);
        }
        System.out.println("STRESS-DONE"); System.out.flush();
    }
}
