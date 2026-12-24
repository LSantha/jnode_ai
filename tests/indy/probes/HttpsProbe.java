import java.io.InputStream;
import java.net.URL;
import java.security.cert.X509Certificate;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * One-off probe: opens an HTTPS connection with an explicit TLSv1.2
 * SSLContext (trust-all, so no CA store needed) and prints the response
 * code and negotiated cipher suite.
 */
public class HttpsProbe {
    public static void main(String[] args) throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(null, new TrustManager[] { new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String a) { }
            public void checkServerTrusted(X509Certificate[] c, String a) { }
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, null);
        HttpsURLConnection.setDefaultSSLSocketFactory(ctx.getSocketFactory());
        HttpsURLConnection.setDefaultHostnameVerifier(new HostnameVerifier() {
            public boolean verify(String h, SSLSession s) { return true; }
        });
        String url = args.length > 0 ? args[0] : "https://example.com/";
        HttpsURLConnection c = (HttpsURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        int code = c.getResponseCode();
        System.out.println("HTTPS-CODE=" + code);
        System.out.println("HTTPS-CIPHER=" + c.getCipherSuite());
        int total = 0;
        if (code < 400) {
            InputStream in = c.getInputStream();
            int r;
            byte[] buf = new byte[512];
            while (total < 256 && (r = in.read(buf)) > 0) {
                total += r;
            }
            in.close();
        }
        System.out.println("HTTPS-BYTES=" + total);
        System.out.println("HTTPS-DONE");
    }
}
