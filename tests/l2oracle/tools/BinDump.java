import java.io.File;
import java.io.FileOutputStream;
import java.net.URL;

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

public class BinDump {
    static class FakeResolver extends ObjectResolver {
        int next = 0x100000;
        public int addressOf32(Object object) {
            next += 16;
            return next;
        }
        public long addressOf64(Object object) {
            next += 16;
            return next;
        }
    }

    public static void main(String[] args) throws Exception {
        String root = System.getProperty("jnode.root", ".");
        VmX86Architecture32 arch = new VmX86Architecture32();
        java.util.ArrayList urls = new java.util.ArrayList();
        urls.add(new File(root + "/core/build/classes").toURL());
        urls.add(new File(root + "/distr/build/classes").toURL());
        urls.add(new URL("jar:" + new File(root + "/all/lib/classlib.jar").toURL() + "!/"));
        String extraCp = System.getProperty("jnode.extra.cp");
        if (extraCp != null) {
            String[] parts = extraCp.split(":");
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].length() > 0) {
                    urls.add(new File(parts[i]).toURL());
                }
            }
        }
        VmSystemClassLoader loader = new VmSystemClassLoader(
            (URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        VmType.initializeForBootImage(loader);
        X86CpuID cpuId = X86CpuID.createID("pentium");

        VmType type = loader.loadClass(args[0], true);
        if (args.length > 3 && args[3].equals("resolve")) {
            type.resolveCpRefs();
        }
        VmMethod method = null;
        int n = type.getNoDeclaredMethods();
        String sigFilter = (args.length > 4) ? args[4] : null;
        for (int i = 0; i < n; i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (args[1].equals(m.getName())) {
                if (sigFilter != null && m.getSignature().indexOf(sigFilter) < 0) {
                    continue;
                }
                method = m;
            }
        }
        if (method == null) {
            throw new RuntimeException("method not found: " + args[1]);
        }

        X86BinaryAssembler os = new X86BinaryAssembler(cpuId, Mode.CODE32, 0);
        os.setResolver(new FakeResolver());
        VmByteCode code = method.getBytecode();
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        // isBootstrap=false to match the runtime compile path (the guest
        // forces methods at runtime, never as bootstrap); helper code
        // emission differs between the two.
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, false);
        helper.setMethod(method);
        CompiledMethod cm = new CompiledMethod(1);
        TypeSizeInfo typeSizeInfo = loader.getArchitecture().getTypeSizeInfo();
        X86StackFrame stackFrame = new X86StackFrame(os, helper, method, context, cm);

        IRControlFlowGraph cfg = new IRControlFlowGraph(code);
        IRGenerator irg = new IRGenerator(cfg, typeSizeInfo, method.getDeclaringClass().getLoader());
        BytecodeParser.parse(code, irg);
        X86Level2Compiler.initMethodArguments(method, stackFrame, typeSizeInfo, irg);
        X86CodeGenerator x86cg = new X86CodeGenerator(method, os, code.getLength(), typeSizeInfo, stackFrame);
        X86Level2Compiler.constructAndOptimize(cfg);
        X86Level2Compiler.optimizeOnce(cfg);

        if (args.length > 3 && args[3].equals("irssa")) {
            System.out.println("=== IR (SSA, pre-deSSA) for "
                + args[0] + "." + args[1] + " ===");
            for (Object b : cfg) {
                org.jnode.vm.compiler.ir.IRBasicBlock bb =
                    (org.jnode.vm.compiler.ir.IRBasicBlock) b;
                System.out.println(bb + " (start=" + bb.getStartPC()
                    + " end=" + bb.getEndPC()
                    + " excHandler=" + bb.isStartOfExceptionHandler() + ")");
                for (Object p : bb.getPredecessors()) {
                    System.out.println("  pred: " + p);
                }
                java.util.List quads = bb.getQuads();
                for (int i = 0; i < quads.size(); i++) {
                    System.out.println("  " + quads.get(i));
                }
            }
            return;
        }
        X86Level2Compiler.deSSAAndFixup(cfg);

        if (args.length > 3 && args[3].equals("irdump")) {
            System.out.println("=== IR after deSSAAndFixup for "
                + args[0] + "." + args[1] + " ===");
            for (Object b : cfg) {
                org.jnode.vm.compiler.ir.IRBasicBlock bb =
                    (org.jnode.vm.compiler.ir.IRBasicBlock) b;
                System.out.println(bb + " (start=" + bb.getStartPC()
                    + " end=" + bb.getEndPC()
                    + " excHandler=" + bb.isStartOfExceptionHandler() + ")");
                for (Object p : bb.getPredecessors()) {
                    System.out.println("  pred: " + p);
                }
                java.util.List quads = bb.getQuads();
                for (int i = 0; i < quads.size(); i++) {
                    System.out.println("  " + quads.get(i));
                }
            }
            return;
        }

        LinearScanAllocator lsa = X86Level2Compiler.allocateRanges(cfg);
        X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
        byte[] data = os.getBytes();
        int len = os.getLength();
        FileOutputStream fos = new FileOutputStream(args[2]);
        fos.write(data, 0, len);
        fos.close();
        System.out.println("wrote " + len + " bytes");
    }
}
