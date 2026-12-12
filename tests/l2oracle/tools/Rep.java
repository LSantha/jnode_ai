import java.io.*;

public class Rep {
    static void resetVm() throws Exception {
        java.lang.reflect.Field f =
            org.jnode.vm.facade.VmUtils.class.getDeclaredField("VM_INSTANCE");
        f.setAccessible(true);
        f.set(null, null);
    }

    static String dump(String cls, String m) throws Exception {
        resetVm();
        PrintStream old = System.out;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        System.setOut(new PrintStream(bos));
        try {
            org.jnode.vm.compiler.ir.L2Dump.main(new String[]{cls, m});
        } finally {
            System.setOut(old);
        }
        return bos.toString();
    }

    public static void main(String[] a) throws Exception {
        String first = dump("org.jnode.vm.scheduler.MonitorManager", "monitorEnter");
        // perturb: compile other methods in the same JVM (fresh loaders each,
        // but statics persist) to expose order-dependent codegen
        String[] others = {
            "org.jnode.vm.classmgr.VmType:doInitialize",
            "org.jnode.vm.classmgr.VmType:loadFromBootClassArray",
            "java.lang.String:equals",
            "org.jnode.vm.scheduler.MonitorManager:monitorExit",
            "org.jnode.vm.classmgr.VmType:initialize",
        };
        for (String o : others) {
            String[] p = o.split(":");
            dump(p[0], p[1]);
        }
        String last = dump("org.jnode.vm.scheduler.MonitorManager", "monitorEnter");
        if (first.equals(last)) {
            System.out.println("DETERMINISTIC: identical output");
        } else {
            System.out.println("NONDETERMINISTIC: outputs differ!");
            String[] f = first.split("\n"), l = last.split("\n");
            int n = Math.min(f.length, l.length);
            for (int i = 0; i < n; i++) {
                if (!f[i].equals(l[i])) {
                    System.out.println("FIRST-DIFF at line " + i + ":");
                    System.out.println("  A: " + f[i]);
                    System.out.println("  B: " + l[i]);
                    break;
                }
            }
            System.out.println("lengths: " + f.length + " vs " + l.length);
        }
    }
}
