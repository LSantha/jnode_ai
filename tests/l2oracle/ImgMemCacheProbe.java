/*
 * Guest bisection probe for issue #923: javax.imageio.ImageIO.read(InputStream)
 * NPEs on JNode at MemoryCache.read(MemoryCache.java:293) (the baload
 * `buf[(int)(pos % BUFFER_LENGTH)]`), so the desktop background never loads
 * ("ERROR [Desktop]: Error loading desktop background" after startawt).
 *
 * Raw java.io reads and the plugin-jar URL stream both work in the guest, and
 * the same classlib path works on the host JVM. Measured 2026-11-12 on the
 * shipped-config cd-x86-lite image (VirtualBox, all-plugins entry):
 *
 *   E: no-arg read() x 12 on MemoryCacheImageInputStream -> FAILED, the NPE
 *   F: read(new byte[8],0,8) over the same stream          -> n=8   (works)
 *   G: read(new byte[70],0,70) over the same stream        -> n=70  (works)
 *   H: no-arg reads crossing the 8192 block boundary       -> same NPE
 *
 * i.e. the failing sub-path is exactly the no-arg read() -> MemoryCache.read(J)
 * baload; the 3-arg arraycopy path over the identical blocks succeeds.
 *
 * Usage in the guest (all-plugins image, javac present):
 *   javac -d /jnode/tmp/ox /jnode/tmp/ox/ImgMemCacheProbe.java
 *   cd /jnode/tmp/ox && java ImgMemCacheProbe /jnode/tmp/ox/tiny.png
 * The probe writes a minimal 1x1 RGBA PNG (70 bytes) to the given path itself,
 * so no host-side file staging is needed.
 */

import java.io.FileInputStream;
import java.io.FileOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

public class ImgMemCacheProbe {
    // A minimal 1x1 RGBA PNG (70 bytes): the same mechanism as the desktop's
    // JNode_logo_trans.png, but file-independent and embeddable.
    private static final byte[] PNG = {
        (byte) 137, (byte) 80, (byte) 78, (byte) 71, (byte) 13, (byte) 10,
        (byte) 26, (byte) 10, (byte) 0, (byte) 0, (byte) 0, (byte) 13,
        (byte) 73, (byte) 72, (byte) 68, (byte) 82, (byte) 0, (byte) 0,
        (byte) 0, (byte) 1, (byte) 0, (byte) 0, (byte) 0, (byte) 1, (byte) 8,
        (byte) 6, (byte) 0, (byte) 0, (byte) 0, (byte) 31, (byte) 21,
        (byte) 196, (byte) 137, (byte) 0, (byte) 0, (byte) 0, (byte) 13,
        (byte) 73, (byte) 68, (byte) 65, (byte) 84, (byte) 120, (byte) 218,
        (byte) 99, (byte) 248, (byte) 223, (byte) 192, (byte) 240, (byte) 31,
        (byte) 0, (byte) 6, (byte) 128, (byte) 2, (byte) 127, (byte) 207,
        (byte) 18, (byte) 9, (byte) 241, (byte) 0, (byte) 0, (byte) 0,
        (byte) 0, (byte) 73, (byte) 69, (byte) 78, (byte) 68, (byte) 174,
        (byte) 66, (byte) 96, (byte) 130
    };

    public static void main(String[] args) throws Exception {
        String path = args[0];
        FileOutputStream fos = new FileOutputStream(path);
        fos.write(PNG);
        fos.close();
        System.out.println("S wrote " + PNG.length);

        // E: no-arg read() x 12 (the MemoryCache.read(J) baload path)
        try {
            MemoryCacheImageInputStream s =
                new MemoryCacheImageInputStream(new FileInputStream(path));
            StringBuilder sb = new StringBuilder("E");
            for (int i = 0; i < 12; i++) {
                sb.append(' ').append(s.read());
            }
            s.close();
            System.out.println(sb.toString());
        } catch (Throwable t) {
            System.out.println("E FAILED " + t);
            dump(t);
        }

        // F: 3-arg read into a byte[8] (the arraycopy path)
        try {
            MemoryCacheImageInputStream s =
                new MemoryCacheImageInputStream(new FileInputStream(path));
            byte[] h = new byte[8];
            int n = s.read(h, 0, 8);
            s.close();
            System.out.println("F n=" + n);
        } catch (Throwable t) {
            System.out.println("F FAILED " + t);
        }

        // G: 3-arg read of the whole file
        try {
            MemoryCacheImageInputStream s =
                new MemoryCacheImageInputStream(new FileInputStream(path));
            byte[] h = new byte[70];
            int n = s.read(h, 0, 70);
            s.close();
            System.out.println("G n=" + n);
        } catch (Throwable t) {
            System.out.println("G FAILED " + t);
        }

        // H: no-arg reads crossing the 8192 block boundary
        try {
            MemoryCacheImageInputStream s =
                new MemoryCacheImageInputStream(new FileInputStream(path));
            int last = -2;
            for (int i = 0; i < 8300; i++) {
                last = s.read();
                if (last == -1) {
                    break;
                }
            }
            s.close();
            System.out.println("H last=" + last);
        } catch (Throwable t) {
            System.out.println("H FAILED " + t);
            dump(t);
        }
    }

    /** Bounded stack trace to the serial console (max 25 lines). */
    private static void dump(Throwable t) {
        java.io.StringWriter sw = new java.io.StringWriter();
        java.io.PrintWriter pw = new java.io.PrintWriter(sw);
        t.printStackTrace(pw);
        pw.flush();
        String[] lines = sw.toString().split("\n");
        int n = Math.min(lines.length, 25);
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
}
