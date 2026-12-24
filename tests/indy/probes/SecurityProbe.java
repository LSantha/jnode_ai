import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;
import javax.net.ssl.SSLContext;

/**
 * Exercises the Java 8 security/TLS stack: SHA-256, SHA1PRNG, AES/CBC,
 * the default KeyStore and a TLS 1.2 SSLContext.
 */
public class SecurityProbe {
    private static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(String.format("%02x", b[i] & 0xff));
        }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest("abc".getBytes(StandardCharsets.UTF_8));
        System.out.println("SHA=" + hex(d, 4));
        System.out.flush();

        SecureRandom sr = SecureRandom.getInstance("SHA1PRNG");
        byte[] rnd = new byte[8];
        sr.nextBytes(rnd);
        System.out.println("RNG=" + rnd.length);
        System.out.flush();

        javax.security.auth.x500.X500Principal ignored = null;
        java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("EC");
        kpg.initialize(256);
        java.security.KeyPair kp = kpg.generateKeyPair();
        java.security.Signature esig = java.security.Signature.getInstance("SHA256withECDSA");
        esig.initSign(kp.getPrivate());
        esig.update("abc".getBytes(StandardCharsets.UTF_8));
        byte[] ecSig = esig.sign();
        esig.initVerify(kp.getPublic());
        esig.update("abc".getBytes(StandardCharsets.UTF_8));
        System.out.println("EC=" + esig.verify(ecSig));
        System.out.flush();

        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(128);
        SecretKey key = kg.generateKey();
        byte[] iv = new byte[16];
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, key, new IvParameterSpec(iv));
        byte[] ct = c.doFinal("jnode".getBytes(StandardCharsets.UTF_8));
        Cipher d2 = Cipher.getInstance("AES/CBC/PKCS5Padding");
        d2.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(iv));
        String pt = new String(d2.doFinal(ct), StandardCharsets.UTF_8);
        System.out.println("CIPHER=" + pt);
        System.out.flush();

        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        System.out.println("KEYSTORE=" + (ks != null));
        System.out.flush();

        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(null, null, null);
        System.out.println("TLS=" + ctx.getProtocol());
        System.out.flush();

        System.out.println("SEC-DONE");
        System.out.flush();
    }
}
