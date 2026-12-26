import java.io.File;

import java.net.URL;

import org.jnode.assembler.ObjectResolver;
import org.jnode.assembler.NativeStream;
import org.jnode.assembler.x86.X86BinaryAssembler;
import org.jnode.assembler.x86.X86Constants.Mode;
import org.jnode.vm.VmImpl;
import org.jnode.vm.VmSystemClassLoader;
import org.jnode.vm.classmgr.VmByteCode;
import org.jnode.vm.classmgr.VmInterpretedExceptionHandler;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.bytecode.BytecodeParser;
import org.jnode.vm.compiler.CompiledExceptionHandler;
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
 * Dumps the L2 exception-handler table (start/end/handler code offsets)
 * alongside the bytecode handler table, to verify range coverage.
 * Usage: XTableDump <class> <method>
 */
public class XTableDump {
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
        VmSystemClassLoader loader = new VmSystemClassLoader(
            (URL[]) urls.toArray(new URL[urls.size()]), arch);
        new VmImpl("?", arch, loader.getSharedStatics(), true, loader, null);
        VmType.initializeForBootImage(loader);
        X86CpuID cpuId = X86CpuID.createID("pentium");

        VmType type = loader.loadClass(args[0], true);
        VmMethod method = null;
        int n = type.getNoDeclaredMethods();
        for (int i = 0; i < n; i++) {
            VmMethod m = type.getDeclaredMethod(i);
            if (args[1].equals(m.getName())) {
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
        System.out.println("code length = " + os.getLength());

        System.out.println("bytecode handlers:");
        VmByteCode bc = method.getBytecode();
        int nh = bc.getNoExceptionHandlers();
        for (int i = 0; i < nh; i++) {
            VmInterpretedExceptionHandler eh = bc.getExceptionHandler(i);
            System.out.println("  bc[" + i + "] start=" + eh.getStartPC()
                + " end=" + eh.getEndPC() + " handler=" + eh.getHandlerPC()
                + " type=" + eh.getCatchType());
        }
        System.out.println("compiled handlers:");
        CompiledExceptionHandler[] ceh = cm.getExceptionHandlers();
        for (int i = 0; i < ceh.length; i++) {
            NativeStream.ObjectRef s = ceh[i].getStartPc();
            NativeStream.ObjectRef e = ceh[i].getEndPc();
            NativeStream.ObjectRef hnd = ceh[i].getHandler();
            System.out.println("  cm[" + i + "] start=" + s.getOffset()
                + " end=" + e.getOffset() + " handler=" + hnd.getOffset());
        }
    }
}
