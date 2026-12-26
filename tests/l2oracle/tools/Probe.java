import java.io.File;
import java.net.URL;
import java.util.ArrayList;

import org.jnode.vm.VmImpl;
import org.jnode.vm.VmSystemClassLoader;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.facade.VmUtils;
import org.jnode.vm.compiler.EntryPoints;
import org.jnode.vm.x86.VmX86Architecture32;

/**
 * Minimal repro: load one class (no resolve), then touch each method signature.
 * Watchdog prints a heartbeat so hangs are attributable.
 */
public class Probe {
    static volatile String where = "start";

    static void collect(File dir, String pkg, ArrayList out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (f.isDirectory()) {
                collect(f, pkg + f.getName() + ".", out);
            } else if (f.getName().endsWith(".class") && f.getName().indexOf('$') < 0) {
                String n = f.getName();
                out.add(pkg + n.substring(0, n.length() - 6));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        final String target = args[0];
        Thread wd = new Thread() {
            public void run() {
                try {
                    for (int i = 0; i < 12; i++) {
                        Thread.sleep(5000);
                        System.out.println("WD " + (i * 5) + "s at=" + where);
                        System.out.flush();
                    }
                } catch (InterruptedException e) {
                    // done
                }
            }
        };
        wd.setDaemon(true);
        wd.start();

        String root = System.getProperty("jnode.root", ".");
        VmX86Architecture32 arch = new VmX86Architecture32();
        ArrayList urls = new ArrayList();
        urls.add(new File(root + "/core/build/classes").toURL());
        urls.add(new File(root + "/distr/build/classes").toURL());
        urls.add(new URL("jar:" + new File(root + "/all/lib/classlib.jar").toURL() + "!/"));
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--cpdir=")) {
                urls.add(new File(args[i].substring(8)).toURL());
            }
        }
        VmSystemClassLoader loader = new VmSystemClassLoader(
            (URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        VmType.initializeForBootImage(loader);
        new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);

        // Optional: --preload=<dir>:<pkg> to mimic census loader state
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--preload=")) {
                String spec = args[i].substring(10);
                int ci = spec.indexOf(':');
                String dir = spec.substring(0, ci);
                String pkg = spec.substring(ci + 1);
                ArrayList names = new ArrayList();
                collect(new File(root + "/" + dir), pkg, names);
                System.out.println("PRELOAD " + dir + " classes=" + names.size());
                System.out.flush();
                int linked = 0;
                for (int k = 0; k < names.size(); k++) {
                    try {
                        VmType pt = loader.loadClass((String) names.get(k), false);
                        try { pt.link(); linked++; } catch (Throwable lx) { }
                    } catch (Throwable x) { }
                }
                System.out.println("PRELOADED linked=" + linked + "/" + names.size());
                System.out.flush();
            }
        }
        VmType t = loader.loadClass(target, false);
        where = "loaded, resolving";
        System.out.println("LOADED " + t.getName());
        System.out.flush();
        where = "link";
        try {
            t.link();
            System.out.println("LINKED ok");
        } catch (Throwable x) {
            System.out.println("LINK-THROW " + x);
            x.printStackTrace(System.out);
        }
        System.out.flush();
        // Dump superclass chain
        Object cur = t;
        try {
            java.lang.reflect.Method gsc = cur.getClass().getMethod("getSuperClass");
            java.lang.reflect.Method gmt = cur.getClass().getMethod("getMethodTable");
            java.lang.reflect.Method gnm = cur.getClass().getMethod("getName");
            for (int d = 0; d < 6 && cur != null; d++) {
                Object mt = gmt.invoke(cur);
                int len = mt == null ? -1 : java.lang.reflect.Array.getLength(mt);
                System.out.println("CHAIN[" + d + "] " + gnm.invoke(cur) + " methodTableLen=" + len);
                cur = gsc.invoke(cur);
            }
            System.out.flush();
        } catch (Throwable x) {
            System.out.println("CHAIN-THROW " + x);
        }
        // Direct lookup of a known-inherited method: --lookup=name:sig
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--lookup=")) continue;
            String spec = args[i].substring(9);
            int ci = spec.indexOf(':');
            String mname = spec.substring(0, ci);
            String msig = spec.substring(ci + 1);
            try {
                java.lang.reflect.Method gm = t.getClass().getMethod("getMethod", String.class, String.class);
                gm.setAccessible(true);
                Object m = gm.invoke(t, mname, msig);
                System.out.println("LOOKUP " + mname + msig + " -> " + m);
            } catch (Throwable x) {
                System.out.println("LOOKUP-THROW " + x);
                x.printStackTrace(System.out);
            }
            System.out.flush();
        }
        int n = t.getNoDeclaredMethods();
        System.out.println("METHODS " + n);
        System.out.flush();
        for (int j = 0; j < n; j++) {
            VmMethod m = t.getDeclaredMethod(j);
            where = "nargs " + m.getName();
            int na;
            try {
                na = m.getNoArguments();
            } catch (Throwable x) {
                System.out.println("NARGS-THROW " + m.getName() + " " + x);
                x.printStackTrace(System.out);
                System.out.flush();
                continue;
            }
            where = "bytecode " + m.getName();
            Object bc;
            try {
                bc = m.getBytecode();
            } catch (Throwable x) {
                System.out.println("BC-THROW " + m.getName() + " " + x);
                System.out.flush();
                continue;
            }
            System.out.println("OK " + m.getName() + " nargs=" + na + " native=" + m.isNative() + " abstract=" + m.isAbstract() + " bcNull=" + (bc == null));
            System.out.flush();
        }
        where = "done";
        System.out.println("PROBE_DONE");
        System.exit(0);
    }
}
