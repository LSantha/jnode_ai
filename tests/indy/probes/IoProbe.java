import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Exercises the Java 8 IO/NIO additions: BufferedReader.lines,
 * UncheckedIOException, CharSequence chars(), Charset/StandardCharsets,
 * ByteBuffer views/order and the stream classes.
 */
public class IoProbe {
    public static void main(String[] args) throws Exception {
        BufferedReader br = new BufferedReader(new StringReader("a\nb\nc"));
        System.out.println("LINES=" + br.lines().count());
        System.out.flush();

        Charset utf8 = StandardCharsets.UTF_8;
        ByteBuffer bb = utf8.encode("hello");
        System.out.println("CHARSET=" + utf8.decode(bb).toString() + "/" + utf8.encode("hello").remaining());
        System.out.flush();

        ByteBuffer buf = ByteBuffer.allocate(16);
        buf.putInt(0x01020304).flip();
        System.out.println("BB=" + Integer.toHexString(buf.getInt()) + "/" + ByteBuffer.allocate(4).order());
        System.out.flush();

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintWriter pw = new PrintWriter(bos);
        pw.append("x");
        pw.close();
        byte[] b = bos.toByteArray();
        System.out.println("BAOS=" + new String(b, StandardCharsets.UTF_8) + "/" + b.length);
        System.out.flush();

        System.out.println("UIO=" + new UncheckedIOException(new IOException("x")).getCause().getMessage());
        System.out.flush();

        CharBuffer cb = CharBuffer.wrap("abc");
        System.out.println("CHARS=" + cb.chars().count());
        System.out.flush();

        System.out.println("IO-DONE");
        System.out.flush();
    }
}
