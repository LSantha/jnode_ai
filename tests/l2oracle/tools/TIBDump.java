import java.io.File;
import java.net.URL;

import org.jnode.vm.VmImpl;
import org.jnode.vm.VmSystemClassLoader;
import org.jnode.vm.classmgr.VmInstanceMethod;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmClassType;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.x86.VmX86Architecture32;

/**
 * Dumps a class's TIB method entries and each method's tibOffset.
 * Usage: TIBDump <className> [methodName]
 */
public class TIBDump {
    public static void main(String[] args) throws Exception {
        String root = System.getProperty("jnode.root", ".");
        VmX86Architecture32 arch = new VmX86Architecture32();
        java.util.ArrayList urls = new java.util.ArrayList();
        urls.add(new File(root + "/core/build/classes").toURL());
        urls.add(new File(root + "/distr/build/classes").toURL());
        urls.add(new URL("jar:" + new File(root + "/all/lib/classlib.jar").toURL() + "!/"));
        VmSystemClassLoader loader = new VmSystemClassLoader(
            (URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        VmType.initializeForBootImage(loader);

        VmClassType type = (VmClassType) loader.loadClass(args[0], true);
        try {
            type.getClass().getMethod("link").invoke(type);
        } catch (Throwable t) {
        }
        Object[] tib = type.getTIB();
        System.out.println("TIB length = " + tib.length);
        for (int i = 0; i < tib.length && i < 48; i++) {
            Object o = tib[i];
            if (o instanceof VmMethod) {
                VmMethod m = (VmMethod) o;
                String tibOff = "";
                if (m instanceof VmInstanceMethod) {
                    tibOff = " tibOff=" + ((VmInstanceMethod) m).getTibOffset();
                }
                System.out.println("TIB[" + i + "] = " + m.getName()
                    + m.getSignature() + tibOff);
            } else if (o != null) {
                System.out.println("TIB[" + i + "] = " + o.getClass().getName());
            } else {
                System.out.println("TIB[" + i + "] = null");
            }
        }
        if (args.length > 1) {
            int n = type.getNoDeclaredMethods();
            for (int i = 0; i < n; i++) {
                VmMethod m = type.getDeclaredMethod(i);
                if (args[1].equals(m.getName())) {
                    String tibOff = "";
                    if (m instanceof VmInstanceMethod) {
                        tibOff = " tibOff=" + ((VmInstanceMethod) m).getTibOffset();
                    }
                    System.out.println("DECLARED " + m.getName()
                        + m.getSignature() + tibOff);
                }
            }
        }
    }
}
