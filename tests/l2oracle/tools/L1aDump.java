import java.io.File;
import java.io.FileOutputStream;
import java.net.URL;

import org.jnode.assembler.ObjectResolver;
import org.jnode.assembler.x86.X86BinaryAssembler;
import org.jnode.assembler.x86.X86Constants.Mode;
import org.jnode.vm.VmImpl;
import org.jnode.vm.VmSystemClassLoader;
import org.jnode.vm.classmgr.VmMethod;
import org.jnode.vm.classmgr.VmType;
import org.jnode.vm.x86.VmX86Architecture32;
import org.jnode.vm.x86.X86CpuID;
import org.jnode.vm.x86.compiler.l1a.X86Level1ACompiler;

/**
 * Host L1A reference dump: compiles one method with the L1A backend
 * (known-good codegen) to compare against the L2 BinDump for the same
 * method. Usage: L1aDump <class> <method> <out.bin>
 */
public class L1aDump {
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

        X86Level1ACompiler compiler = new X86Level1ACompiler();
        compiler.initialize(loader);
        X86BinaryAssembler os = new X86BinaryAssembler(cpuId, Mode.CODE32, 0);
        os.setResolver(new FakeResolver());
        compiler.compileBootstrap(method, os, 1);
        byte[] data = os.getBytes();
        int len = os.getLength();
        FileOutputStream fos = new FileOutputStream(args[2]);
        fos.write(data, 0, len);
        fos.close();
        System.out.println("wrote " + len + " bytes");
    }
}
