import java.io.File;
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

public class EipMatch {
    static class FakeResolver extends ObjectResolver {
        int next = 0x100000;
        public int addressOf32(Object object) { next += 16; return next; }
        public long addressOf64(Object object) { next += 16; return next; }
    }

    static final int[][] PATTERNS = {
    // L2 bootimage crash: push eax; push ebx; mov eax,<relocated imm>; call [eax+0x24]
    {0x50, 0x53, 0xB8, -1, -1, -1, -1, 0xFF, 0x50, 0x24}
};
static final String[] PNAMES = {
    "callEax24"
};


    static VmX86Architecture32 arch;
    static EntryPoints context;
    static TypeSizeInfo typeSizeInfo;
    static X86CpuID cpuId;
    static int compiled = 0, failed = 0;

    static byte[] compileOne(VmMethod method) throws Exception {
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
        byte[] data = os.getBytes();
        byte[] out = new byte[os.getLength()];
        System.arraycopy(data, 0, out, 0, os.getLength());
        return out;
    }

    static void collectClasses(File dir, String pkg, List<String> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (f.isDirectory()) {
                collectClasses(f, pkg + f.getName() + ".", out);
            } else if (f.getName().endsWith(".class")) {
                out.add(pkg + f.getName().substring(0, f.getName().length() - 6));
            }
        }
    }

    static boolean matchAt(byte[] code, int off, int[] pat) {
        if (off + pat.length > code.length) return false;
        for (int i = 0; i < pat.length; i++) {
            int p = pat[i];
            if (p == -1 || p == -2) continue;
            if ((code[off + i] & 0xFF) != p) return false;
        }
        return true;
    }

    // ret opcode (C2 xx 00 or C3) must appear within 24 bytes after the pattern start
    static boolean hasRet(byte[] code, int off) {
        for (int i = off; i < off + 40 && i < code.length - 2; i++) {
            int b = code[i] & 0xFF;
            if (b == 0xC2 && (code[i + 2] & 0xFF) == 0x00) return true;
            if (b == 0xC3) return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        String root = System.getProperty("jnode.root", ".");
        arch = new VmX86Architecture32();
        ArrayList urls = new ArrayList();
        urls.add(new File(root + "/core/build/classes").toURL());
        urls.add(new File(root + "/distr/build/classes").toURL());
        urls.add(new URL("jar:" + new File(root + "/all/lib/classlib.jar").toURL() + "!/"));
        VmSystemClassLoader loader = new VmSystemClassLoader(
            (URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        VmType.initializeForBootImage(loader);
        cpuId = X86CpuID.createID("pentium");
        context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();

        List<String> names = new ArrayList<String>();
        if (args.length == 0) {
            collectClasses(new File(root + "/core/build/classes/org/jnode/vm"), "org.jnode.vm.", names);
        } else {
            // each arg is "relativeDirAbsPrefix:namePrefix" or "dirAbs:namePrefix"
            for (int a = 0; a < args.length; a++) {
                String[] pr = args[a].split(":");
                collectClasses(new File(pr[0]), pr[1], names);
            }
        }
        System.out.println("classes: " + names.size());
        for (int i = 0; i < names.size(); i++) {
            VmType t;
            try {
                t = loader.loadClass((String) names.get(i), true);
                t.resolveCpRefs();
            } catch (Throwable x) { continue; }
            int n = 0;
            try { n = t.getNoDeclaredMethods(); } catch (Throwable x) { continue; }
            for (int j = 0; j < n; j++) {
                VmMethod m;
                try { m = t.getDeclaredMethod(j); } catch (Throwable x) { continue; }
                try {
                    if (m.isNative() || m.isAbstract()) continue;
                    if (m.getBytecode() == null) continue;
                    byte[] c = compileOne(m);
                    compiled++;
                    for (int k = 0; k < c.length; k++) {
                        for (int p = 0; p < PATTERNS.length; p++) {
                            if (matchAt(c, k, PATTERNS[p])
                                && (System.getenv("NOHASNORET") != null
                                    || hasRet(c, k + PATTERNS[p].length))) {
                                System.out.println(PNAMES[p] + " -> " + names.get(i) + "."
                                    + m.getName() + " " + m.getSignature());
                            }
                        }
                    }
                } catch (Throwable x) {
                    failed++;
                }
            }
        }
        System.out.println("bulk compiled=" + compiled + " failed=" + failed);
    }
}
