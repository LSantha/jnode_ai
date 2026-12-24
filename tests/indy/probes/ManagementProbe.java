import java.io.StringReader;
import java.lang.management.MemoryMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ManagementFactory;
import javax.management.MBeanServer;
import javax.management.MBeanServerFactory;
import javax.transaction.xa.XAResource;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

/**
 * Exercises the Phase H management/JMX and JAXP stacks.
 */
public class ManagementProbe {
    public static void main(String[] args) throws Exception {
        OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        System.out.println("OS=" + (os.getAvailableProcessors() > 0));
        System.out.flush();
        RuntimeMXBean rt = ManagementFactory.getRuntimeMXBean();
        System.out.println("RT=" + (rt.getName() != null));
        System.out.flush();
        MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
        System.out.println("MEM=" + (mem.getHeapMemoryUsage().getUsed() > 0));
        System.out.flush();
        MBeanServer mbs = MBeanServerFactory.createMBeanServer();
        System.out.println("MBS=" + (mbs.getDefaultDomain() != null));
        System.out.flush();
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document doc = db.parse(new InputSource(new StringReader("<root><a/></root>")));
        System.out.println("XML=" + doc.getDocumentElement().getTagName() + "/"
                + doc.getElementsByTagName("a").getLength());
        System.out.flush();
        TransformerFactory tf = TransformerFactory.newInstance();
        System.out.println("XSLT=" + (tf.newTransformer() != null));
        System.out.flush();
        System.out.println("MGMT-DONE");
        System.out.flush();
    }
}
