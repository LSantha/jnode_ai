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

/**
 * Sequential-compile pollution probe: compiles method1 (discarded) then
 * method2 (written) in ONE JVM, same pipeline as BinDump.
 * Usage: SeqDump <class> <first> <second> <out.bin>
 * Diff <out.bin> against a fresh-JVM BinDump of <second> to detect
 * cross-compile state pollution.
 */
public class SeqDump {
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

    static VmSystemClassLoader loader;
    static X86CpuID cpuId;

    static VmMethod find(VmType type, String name) {
        int n = type.getNoDeclaredMethods();
        for (int i = 0; i < n; i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (name.equals(m.getName())) {
                return m;
            }
        }
        throw new RuntimeException("method not found: " + name);
    }

    static byte[] compile(VmMethod method) throws Exception {
        X86BinaryAssembler os = new X86BinaryAssembler(cpuId, Mode.CODE32, 0);
        os.setResolver(new FakeResolver());
        VmByteCode code = method.getBytecode();
        EntryPoints context = new EntryPoints(loader, VmUtils.getVm().getHeapManager(), 1);
        X86CompilerHelper helper = new X86CompilerHelper(os, null, context, true);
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
        X86Level2Compiler.deSSAAndFixup(cfg);

        LinearScanAllocator lsa = X86Level2Compiler.allocateRanges(cfg);
        X86Level2Compiler.generateCode(x86cg, cfg, irg, lsa);
        byte[] data = os.getBytes();
        byte[] out = new byte[os.getLength()];
        System.arraycopy(data, 0, out, 0, out.length);
        return out;
    }

    public static void main(String[] args) throws Exception {
        String root = System.getProperty("jnode.root", ".");
        VmX86Architecture32 arch = new VmX86Architecture32();
        java.util.ArrayList urls = new java.util.ArrayList();
        urls.add(new File(root + "/core/build/classes").toURL());
        urls.add(new File(root + "/distr/build/classes").toURL());
        urls.add(new URL("jar:" + new File(root + "/all/lib/classlib.jar").toURL() + "!/"));
        loader = new VmSystemClassLoader(
            (URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        VmType.initializeForBootImage(loader);
        cpuId = X86CpuID.createID("pentium");

        VmType type = loader.loadClass(args[0], true);
        String[] firsts = args[1].split(",");
        for (int f = 0; f < firsts.length; f++) {
            compile(find(type, firsts[f]));
            System.out.println("first compile done: " + firsts[f]);
        }
        byte[] data = compile(find(type, args[2]));
        FileOutputStream fos = new FileOutputStream(args[3]);
        fos.write(data);
        fos.close();
        System.out.println("wrote " + data.length + " bytes for " + args[2]);
    }
}
