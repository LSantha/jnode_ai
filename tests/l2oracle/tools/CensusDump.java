import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

import org.jnode.assembler.ObjectResolver;
import org.jnode.assembler.x86.X86BinaryAssembler;
import org.jnode.assembler.x86.X86Constants.Mode;
import org.jnode.vm.VmImpl;
import org.jnode.vm.VmSystemClassLoader;
import org.jnode.vm.classmgr.VmByteCode;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.bytecode.BytecodeParser;
import org.jnode.vm.compiler.CompiledMethod;
import org.jnode.vm.compiler.EntryPoints;
import org.jnode.vm.compiler.ir.IRControlFlowGraph;
import org.jnode.vm.compiler.ir.IRGenerator;
import org.jnode.vm.compiler.ir.LinearScanAllocator;
import org.jnode.vm.facade.TypeSizeInfo;
import org.jnode.vm.facade.VmUtils;
import org.jnode.vm.x86.VmX86Architecture32;
import org.jnode.vm.x86.X86CpuID;
import org.jnode.vm.x86.compiler.X86CompilerHelper;
import org.jnode.vm.x86.compiler.l2.X86CodeGenerator;
import org.jnode.vm.x86.compiler.l2.X86Level2Compiler;
import org.jnode.vm.x86.compiler.l2.X86StackFrame;

/**
 * Compile-all census: every method of every class under given roots,
 * through the full L2 pipeline (Binary assembler, bytes discarded).
 * Emits CSV: class, method, sig, status, detail. Heartbeat to stdout.
 */
public class CensusDump {
    static class FakeResolver extends ObjectResolver {
        int next = 0x100000;
        public int addressOf32(Object object) { next += 16; return next; }
        public long addressOf64(Object object) { next += 16; return next; }
    }

    static VmX86Architecture32 arch;
    static VmSystemClassLoader loader;
    static EntryPoints context;
    static TypeSizeInfo typeSizeInfo;
    static X86CpuID cpuId;
    static PrintStream csv;
    static PrintStream stacks;
    static int ok = 0, fail = 0, skip = 0;

    static void compileOne(VmMethod method) throws Exception {
        VmByteCode code = method.getBytecode();
        X86BinaryAssembler os = new X86BinaryAssembler(cpuId, Mode.CODE32, 0);
        os.setResolver(new FakeResolver());
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
        helper.setMethod(method);
        CompiledMethod cm = new CompiledMethod(1);
        X86StackFrame stackFrame = new X86StackFrame(os, helper, method, context, cm);
        IRControlFlowGraph cfg = new IRControlFlowGraph(code);
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, method.getDeclaringClass().getLoader());
        BytecodeParser.parse(code, irg);
        X86Level2Compiler.initMethodArguments(method, stackFrame, typeSizeInfo, irg);
        X86CodeGenerator x86cg = new X86CodeGenerator(method, os, code.getLength(), typeSizeInfo, stackFrame);
        X86Level2Compiler.constructAndOptimize(cfg);
        X86Level2Compiler.optimizeOnce(cfg);
        X86Level2Compiler.deSSAAndFixup(cfg);
        LinearScanAllocator lsa = X86Level2Compiler.allocateRanges(cfg);
        X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
        os.getBytes();
    }

    static void collectClasses(File dir, String pkg, List<String> out, int max) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (out.size() >= max) return;
            if (f.isDirectory()) {
                collectClasses(f, pkg + f.getName() + ".", out, max);
            } else if (f.getName().endsWith(".class")
                && f.getName().indexOf('$') < 0) {
                String n = f.getName();
                out.add(pkg + n.substring(0, n.length() - 6));
            }
        }
    }

    static void diagRef(String refClass, StringBuffer sb) {
        // refClass like org.jnode.vm.compiler.ir.quad.BinaryOperation
        try {
            org.jnode.vm.classmgr.VmType rt = loader.loadClass(refClass, false);
            java.lang.reflect.Method isLinked = org.jnode.vm.classmgr.VmType.class.getDeclaredMethod("isLinked");
            isLinked.setAccessible(true);
            java.lang.reflect.Field fSuper = org.jnode.vm.classmgr.VmType.class.getDeclaredField("superClass");
            fSuper.setAccessible(true);
            java.lang.reflect.Field fMt = org.jnode.vm.classmgr.VmType.class.getDeclaredField("methodTable");
            fMt.setAccessible(true);
            Object cur = rt;
            for (int d = 0; d < 8 && cur != null; d++) {
                Object mt = fMt.get(cur);
                int len = mt == null ? -1 : java.lang.reflect.Array.getLength(mt);
                sb.append("TRC   linkchain[" + d + "] "
                    + ((org.jnode.vm.classmgr.VmType) cur).getName()
                    + " linked=" + isLinked.invoke(cur) + " mtLen=" + len + "\n");
                cur = fSuper.get(cur);
            }
        } catch (Throwable tx) {
            sb.append("TRC   linkchain-err " + oneLine(tx) + "\n");
        }
    }

    static String refClassOf(Throwable x) {
        String m = x.getMessage();
        if (m == null) return null;
        // "ConstMethodRef: a.b.C.member [(...)...] in class ..." or "ConstFieldRef: ..."
        int i = m.indexOf("Ref: ");
        if (i < 0) return null;
        String rest = m.substring(i + 5);
        // class name ends before " [" or "." + member... take up to " in class " or split
        int j = rest.indexOf(" in class ");
        String head = j >= 0 ? rest.substring(0, j) : rest;
        // head = "a.b.C.member [(...)...]" -> strip signature part
        int k = head.indexOf(" [");
        if (k < 0) k = head.indexOf(";");
        if (k >= 0) head = head.substring(0, k);
        // head now "a.b.C.member" -> strip last segment (member name)
        int l = head.lastIndexOf('.');
        if (l < 0) return null;
        // member could be "<init>"; class part may itself end with '.'-separated name
        String cls = head.substring(0, l).trim();
        if (cls.endsWith(".")) cls = cls.substring(0, cls.length() - 1);
        return cls;
    }

    static String oneLine(Throwable x) {
        String m = x.getMessage();
        String s = x.getClass().getName() + (m == null ? "" : ": " + m);
        if (s.length() > 160) s = s.substring(0, 160);
        return s.replace('\n', ' ').replace(',', ';');
    }

    public static void main(String[] args) throws Exception {
        String root = System.getProperty("jnode.root", ".");
        String outPath = args[0];
        int maxClasses = args.length > 1 ? Integer.parseInt(args[1]) : 3000;
        arch = new VmX86Architecture32();
        ArrayList urls = new ArrayList();
        urls.add(new File(root + "/core/build/classes").toURL());
        urls.add(new File(root + "/distr/build/classes").toURL());
        urls.add(new URL("jar:" + new File(root + "/all/lib/classlib.jar").toURL() + "!/"));
        File clib = new File(root + "/all/lib/classlib.jar");
        if (clib.exists()) urls.add(clib.toURL());
        File log4j = new File(root + "/core/lib/log4j-1.2.8.jar");
        if (log4j.exists()) urls.add(log4j.toURL());
        File mmtk = new File(root + "/core/lib/mmtk/mmtk.jar");
        if (mmtk.exists()) urls.add(mmtk.toURL());
        // NOTE: VmSystemClassLoader.getResourceAsStream resolves entries via
        // new URL(base, name), so jar URLs never hit; use extracted dirs.
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--cpdir=")) {
                File d = new File(args[i].substring(8));
                if (d.isDirectory()) urls.add(d.toURL());
            }
        }
        loader = new VmSystemClassLoader((URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        // Bare host harness has no naming service; ClassDecoder.getNativeCodeReplacement
        // calls BootLogInstance.get() for natives without replacement -> NPE -> poisoned
        // ClassInfo (loadClass only catches CNFE/IOException) -> all later loads hang.
        // Bind a stderr BootLog so defines complete normally.
        try {
            org.jnode.naming.InitialNaming.setNameSpace(new org.jnode.naming.AbstractNameSpace() {
                private final java.util.HashMap map = new java.util.HashMap();
                public <T> void bind(Class<T> name, T service) {
                    map.put(name, service);
                    fireServiceBound(name, service);
                }
                public void unbind(Class<?> name) {
                    Object o = map.remove(name);
                    if (o != null) fireServiceUnbound((Class) name, o);
                }
                public <T> T lookup(Class<T> name) throws javax.naming.NameNotFoundException {
                    Object o = map.get(name);
                    if (o == null) throw new javax.naming.NameNotFoundException(name.toString());
                    return (T) o;
                }
                public java.util.Set nameSet() {
                    return map.keySet();
                }
            });
            org.jnode.bootlog.BootLogInstance.set(new org.jnode.bootlog.BootLog() {
                public void debug(String m) { }
                public void debug(String m, Throwable e) { }
                public void error(String m) { System.err.println("BOOTLOG-ERR " + m); }
                public void error(String m, Throwable e) { System.err.println("BOOTLOG-ERR " + m + " " + e); }
                public void fatal(String m) { System.err.println("BOOTLOG-FATAL " + m); }
                public void fatal(String m, Throwable e) { System.err.println("BOOTLOG-FATAL " + m + " " + e); }
                public void info(String m) { }
                public void info(String m, Throwable e) { }
                public void warn(String m) { }
                public void warn(String m, Throwable e) { }
                public void setDebugOut(java.io.PrintStream o) { }
            });
        } catch (Throwable t) {
            // already bound; ignore
        }
        VmType.initializeForBootImage(loader);
        cpuId = X86CpuID.createID("pentium");
        context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        csv = new PrintStream(new FileOutputStream(outPath));
        stacks = new PrintStream(new FileOutputStream(outPath + ".stacks"));

        List<String> names = new ArrayList<String>();
        String walkRoot = System.getProperty("jnode.walk", root + "/core/build/classes/org");
        String walkPkg = System.getProperty("jnode.walkpkg", "org.");
        collectClasses(new File(walkRoot), walkPkg, names, maxClasses);
        System.out.println("classes: " + names.size());
        System.out.flush();
        // Phase 1: define every class WITHOUT resolve. Single-threaded
        // ClassInfo reentrancy deadlocks (loadClass->parse->resolveTypes->
        // loadClass(same)->wait) if definition happens lazily mid-compile.
        ArrayList types = new ArrayList();
        ArrayList tnames = new ArrayList();
        for (int i = 0; i < names.size(); i++) {
            String cn = (String) names.get(i);
            try {
                types.add(loader.loadClass(cn, false));
                tnames.add(cn);
            } catch (Throwable x) {
                csv.println(cn + ",<load>,,LOADFAIL," + oneLine(x));
                fail++;
            }
            if ((i + 1) % 200 == 0) {
                System.out.println("load progress classes=" + (i + 1));
                System.out.flush();
            }
        }
        System.out.println("loaded: " + types.size() + "/" + names.size());
        System.out.flush();
        // Phase 1.5: FULL-LINK every class before compiling any. define() builds
        // an unsorted methodTable and leaves superClass null; only link() sorts
        // the table and sets the superclass chain, and member lookup assumes
        // sorted tables. The real builder loads with resolve=true (linked).
        // Timeout-guarded: a poisoned ClassInfo parks the worker forever.
        {
            java.util.concurrent.ExecutorService lex = java.util.concurrent.Executors.newSingleThreadExecutor();
            int linked = 0, linkfail = 0;
            for (int i = 0; i < types.size(); i++) {
                final VmType t = (VmType) types.get(i);
                final String cn = (String) tnames.get(i);
                final java.util.concurrent.ExecutorService lx = lex;
                java.util.concurrent.Future<String> f = lx.submit(new java.util.concurrent.Callable<String>() {
                    public String call() {
                        try {
                            t.link();
                            return "OK";
                        } catch (Throwable x) {
                            return "LINKFAIL " + oneLine(x);
                        }
                    }
                });
                String res;
                try {
                    res = (String) f.get(30, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException tx) {
                    f.cancel(true);
                    lex = java.util.concurrent.Executors.newSingleThreadExecutor();
                    linkfail++;
                    csv.println(cn + ",<link>,,LINKTIMEOUT,link parked (poisoned ClassInfo?)");
                    continue;
                } catch (Throwable tx) {
                    linkfail++;
                    csv.println(cn + ",<link>,,LINKWORKERERR," + oneLine(tx));
                    continue;
                }
                if (res.startsWith("LINKFAIL")) {
                    linkfail++;
                    csv.println(cn + ",<link>,," + res.replaceFirst(" ", ","));
                } else {
                    linked++;
                }
                if ((i + 1) % 200 == 0) {
                    System.out.println("link progress classes=" + (i + 1) + " linked=" + linked + " linkfail=" + linkfail);
                    System.out.flush();
                }
            }
            lex.shutdownNow();
            System.out.println("linkdone linked=" + linked + " linkfail=" + linkfail);
            System.out.flush();
        }
        int done = 0;
        java.util.concurrent.ExecutorService exec = null;
        for (int i = 0; i < types.size(); i++) {
            final VmType t = (VmType) types.get(i);
            final String cn = (String) tnames.get(i);
            System.err.println("AT " + cn);
            if (exec == null) {
                exec = java.util.concurrent.Executors.newSingleThreadExecutor();
            }
            final java.util.concurrent.ExecutorService ex = exec;
            java.util.concurrent.Future<String> f = ex.submit(new java.util.concurrent.Callable<String>() {
                public String call() {
                    StringBuffer sb = new StringBuffer();
                    int lok = 0, lfail = 0, lskip = 0;
                    // The real boot-image builder loads with resolve=true (linked).
                    // Without link(), inherited member refs spuriously fail to resolve.
                    try {
                        t.link();
                    } catch (Throwable x) {
                        return "0,1,0\nROW " + cn + ",<link>,,LINKFAIL," + oneLine(x) + "\n";
                    }
                    int n = 0;
                    try { n = t.getNoDeclaredMethods(); } catch (Throwable x) { return "0,0,0"; }
                    for (int j = 0; j < n; j++) {
                        VmMethod m;
                        try { m = t.getDeclaredMethod(j); } catch (Throwable x) { continue; }
                        String sig;
                        try { sig = m.getSignature(); } catch (Throwable x) { sig = "?"; }
                        try {
                            if (m.isNative() || m.isAbstract()) { lskip++; continue; }
                            if (m.getBytecode() == null) { lskip++; continue; }
                            compileOne(m);
                            lok++;
                        } catch (Throwable x) {
                            lfail++;
                            sb.append("ROW " + cn + "," + m.getName() + "," + sig + ",FAIL," + oneLine(x) + "\n");
                            if (x instanceof NoSuchMethodError || x instanceof NoSuchFieldError) {
                                String rc = refClassOf(x);
                                sb.append("TRC DIAG refclass=" + rc + "\n");
                                if (rc != null) diagRef(rc, sb);
                            }
                            sb.append("TRC " + cn + "." + m.getName() + ":\n");
                            java.io.StringWriter sw = new java.io.StringWriter();
                            x.printStackTrace(new java.io.PrintWriter(sw));
                            String[] sl = sw.toString().split("\n");
                            for (int q = 0; q < sl.length; q++) {
                                sb.append("TRC " + sl[q] + "\n");
                            }
                        }
                    }
                    return lok + "," + lfail + "," + lskip + "\n" + sb.toString();
                }
            });
            String res;
            try {
                res = (String) f.get(30, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException tx) {
                // Poisoned ClassInfo (RuntimeException during define leaves the
                // ClassInfo incomplete forever; loadClass only guards CNFE/IO).
                // Abandon the parked worker and continue with a fresh thread.
                f.cancel(true);
                exec = null;
                fail++;
                csv.println(cn + ",<class>,,TIMEOUT,worker parked on poisoned ClassInfo?");
                System.err.println("TIMEOUT " + cn + " (abandoning worker)");
                done++;
                continue;
            } catch (Throwable tx) {
                fail++;
                csv.println(cn + ",<class>,,WORKERERR," + oneLine(tx));
                done++;
                continue;
            }
            String[] lines = res.split("\n", -1);
            String[] cnt = lines[0].split(",");
            ok += Integer.parseInt(cnt[0]);
            fail += Integer.parseInt(cnt[1]);
            skip += Integer.parseInt(cnt[2]);
            for (int k = 1; k < lines.length; k++) {
                if (lines[k].startsWith("TRC ")) {
                    stacks.println(lines[k].substring(4));
                } else if (lines[k].startsWith("ROW ")) {
                    csv.println(lines[k].substring(4));
                }
            }
            done++;
            if (done % 200 == 0) {
                System.out.println("progress classes=" + done + " ok=" + ok + " fail=" + fail + " skip=" + skip + " at=" + cn);
                System.out.flush();
            }
        }
        csv.close();
        stacks.close();
        if (exec != null) exec.shutdownNow();
        System.out.println("DONE classes=" + done + " ok=" + ok + " fail=" + fail + " skip=" + skip);
    }
}
