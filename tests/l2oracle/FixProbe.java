/*
 * FixProbe.java (2026-11-13): standalone guest repros for the J-family mauve
 * failures classified on the host with JDK8 -Xbootclasspath/p classlib runs.
 * The classlib logic is proven correct on the host, so every row below that
 * diverges from the recorded host reference is a JNode (VM/L2/NIA) bug.
 *
 * Run in the guest:
 *   javac -d /jnode/tmp/ox /jnode/tmp/ox/FixProbe.java
 *   cd /jnode/tmp/ox && java FixProbe
 * (Host reference: same class, JDK8/11, plain run.)
 */

import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.DecimalFormat;
import java.util.Arrays;

public class FixProbe {

    private static void ex(String tag, Throwable t) {
        System.out.println(tag + " EX " + t);
        java.io.StringWriter sw = new java.io.StringWriter();
        java.io.PrintWriter pw = new java.io.PrintWriter(sw);
        t.printStackTrace(pw);
        pw.flush();
        String[] lines = sw.toString().split("\n");
        int n = Math.min(lines.length, 20);
        for (int i = 0; i < n; i++) {
            String ln = lines[i];
            if (ln.endsWith("\r")) {
                ln = ln.substring(0, ln.length() - 1);
            }
            System.out.println(ln);
        }
        if (lines.length > n) {
            System.out.println("... (" + (lines.length - n) + " more)");
        }
    }

    private static void j1Long() {
        // J1: LongTest runEX NPE @001876BA after check 10; reconstructed to
        // Long.toString(15, 2) -- the first non-radix-10 call.
        long[] vals = {15, 99, -15, 0, Long.MIN_VALUE, Long.MAX_VALUE};
        int[] radixes = {2, 8, 16, 36};
        for (int vi = 0; vi < vals.length; vi++) {
            for (int ri = 0; ri < radixes.length; ri++) {
                String tag = "J1 ts(" + vals[vi] + "," + radixes[ri] + ")";
                try {
                    System.out.println(tag + " = "
                        + Long.toString(vals[vi], radixes[ri]));
                } catch (Throwable t) {
                    ex(tag, t);
                }
            }
        }
        // Radix-10 longs were green in the testlet; confirm anyway.
        try {
            System.out.println("J1 ts10(-34) = " + Long.toString(-34L));
        } catch (Throwable t) {
            ex("J1 ts10(-34)", t);
        }
    }

    private static void j2BigDecimal() {
        // J2: BigDecimal(0.1).toString() AIOOBE(-1) in the guest; host
        // (JDK8 -Xbootclasspath/p pat-math) prints
        // 0.1000000000000000055511151231257827021181583404541015625.
        String tag = "J2 bd(0.1).toString";
        try {
            System.out.println(tag + " = " + new BigDecimal(0.1).toString());
        } catch (Throwable t) {
            ex(tag, t);
        }
        try {
            System.out.println("J2 bd(0.5).toString = "
                + new BigDecimal(0.5).toString());
        } catch (Throwable t) {
            ex("J2 bd(0.5).toString", t);
        }
        try {
            System.out.println("J2 bd-str(0.1).toString = "
                + new BigDecimal("0.1").toString());
        } catch (Throwable t) {
            ex("J2 bd-str(0.1).toString", t);
        }
        try {
            System.out.println("J2 bd(0.1).scale = " + new BigDecimal(0.1).scale());
        } catch (Throwable t) {
            ex("J2 bd(0.1).scale", t);
        }
    }

    private static void j4DecimalFormat() {
        // J4: DecimalFormat.format runEX NPE (varying address in the guest).
        String[][] cases = {
            {"0.##", "1.5"},
            {"#,##0.00", "1234.5"},
            {"0.###E0", "1234.5"},
            {"0000", "42"},
        };
        for (int i = 0; i < cases.length; i++) {
            String tag = "J4 df(" + cases[i][0] + ").format(" + cases[i][1] + ")";
            try {
                DecimalFormat df = new DecimalFormat(cases[i][0]);
                double d = Double.parseDouble(cases[i][1]);
                System.out.println(tag + " = " + df.format(d));
            } catch (Throwable t) {
                ex(tag, t);
            }
        }
        try {
            System.out.println("J4 Double.toString(0.1) = " + 0.1);
        } catch (Throwable t) {
            ex("J4 Double.toString(0.1)", t);
        }
    }

    private static void j7BigInteger() {
        // J7: TestOfToByteArray fail=1; input = 12 bytes with 6 trailing
        // zeros. Host (JDK8, classpath math patched):
        // [32, 33, 34, 35, 36, 37, 0, 0, 0, 0, 0, 0] round-trips.
        byte[] in = {32, 33, 34, 35, 36, 37, 0, 0, 0, 0, 0, 0};
        String tag = "J7 bi(12B).toByteArray";
        try {
            BigInteger x = new BigInteger(in);
            System.out.println(tag + " hex = " + x.toString(16));
            byte[] ba = x.toByteArray();
            System.out.println(tag + " = " + Arrays.toString(ba));
            System.out.println(tag + " roundtrip = " + Arrays.equals(ba, in));
        } catch (Throwable t) {
            ex(tag, t);
        }
        try {
            System.out.println("J7 bi(0x1234567890abcdef12).toByteArray = "
                + Arrays.toString(new BigInteger(
                    "1234567890abcdef12", 16).toByteArray()));
        } catch (Throwable t) {
            ex("J7 bi(0x1234567890abcdef12)", t);
        }
    }

    public static void main(String[] args) {
        j1Long();
        j2BigDecimal();
        j4DecimalFormat();
        j7BigInteger();
        System.out.println("FIXPROBE-DONE");
    }
}
