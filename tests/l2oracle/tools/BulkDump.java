import java.io.File;
import java.io.FileOutputStream;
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

public class BulkDump {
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
    static int compiled = 0, failed = 0;

    static void compileOne(VmMethod method, boolean emit, String out) throws Exception {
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
        if (emit && System.getProperty("buldump.ssa") != null) {
            for (Object b0 : cfg) {
                org.jnode.vm.compiler.ir.IRBasicBlock b =
                    (org.jnode.vm.compiler.ir.IRBasicBlock) b0;
                System.out.println(b + ", stackOffset=" + b.getStackOffset());
                for (Object q0 : b.getQuads()) {
                    org.jnode.vm.compiler.ir.quad.Quad q =
                        (org.jnode.vm.compiler.ir.quad.Quad) q0;
                    if (!q.isDeadCode()) {
                        System.out.println("  " + q);
                    }
                }
            }
            return;
        }
        X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
        if (emit) {
            byte[] data = os.getBytes();
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(data, 0, os.getLength());
            fos.close();
        }
    }

    static void collectClasses(File dir, String pkg, List<String> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (f.isDirectory()) {
                collectClasses(f, pkg + f.getName() + ".", out);
            } else if (f.getName().endsWith(".class") && out.size() < 400) {
                String n = f.getName();
                out.add(pkg + n.substring(0, n.length() - 6));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        String root = System.getProperty("jnode.root", ".");
        arch = new VmX86Architecture32();
        ArrayList urls = new ArrayList();
        urls.add(new File(root + "/core/build/classes").toURL());
        urls.add(new File(root + "/distr/build/classes").toURL());
        urls.add(new URL("jar:" + new File(root + "/all/lib/classlib.jar").toURL() + "!/"));
        loader = new VmSystemClassLoader((URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        VmType.initializeForBootImage(loader);
        cpuId = X86CpuID.createID("pentium");
        context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();

        List<String> names = new ArrayList<String>();
        collectClasses(new File(root + "/core/build/classes/org/jnode/vm"), "org.jnode.vm.", names);
        System.out.println("classes: " + names.size());
        for (int i = 0; i < names.size(); i++) {
            VmType t;
            try {
                t = loader.loadClass((String) names.get(i), true);
            } catch (Throwable x) { continue; }
            int n = 0;
            try { n = t.getNoDeclaredMethods(); } catch (Throwable x) { continue; }
            for (int j = 0; j < n; j++) {
                VmMethod m;
                try { m = t.getDeclaredMethod(j); } catch (Throwable x) { continue; }
                try {
                    if (m.isNative() || m.isAbstract()) continue;
                    if (m.getBytecode() == null) continue;
                    compileOne(m, false, null);
                    compiled++;
                } catch (Throwable x) {
                    failed++;
                }
            }
        }
        System.out.println("bulk compiled=" + compiled + " failed=" + failed);
        // now dump the target in this hot context
        VmType type = loader.loadClass(args[0], true);
        VmMethod method = null;
        int n = type.getNoDeclaredMethods();
        for (int i = 0; i < n; i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (args[1].equals(m.getName())) method = m;
        }
        compileOne(method, true, args[2]);
        System.out.println("wrote " + args[2]);
    }
}
