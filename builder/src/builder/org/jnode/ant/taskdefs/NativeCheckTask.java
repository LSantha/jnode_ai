/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; if not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.ant.taskdefs;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import jdk.internal.org.objectweb.asm.ClassReader;
import jdk.internal.org.objectweb.asm.ClassVisitor;
import jdk.internal.org.objectweb.asm.MethodVisitor;
import jdk.internal.org.objectweb.asm.Opcodes;

import org.apache.tools.ant.BuildException;
import org.jnode.vm.facade.VmUtils;

/**
 * Ant task that checks that the native methods of the class library are
 * properly implemented for JNode.
 * <p>
 * The rules are the ones applied at runtime by
 * {@code org.jnode.vm.classmgr.ClassDecoder}: a native method declared by
 * class {@code p.C} is implemented by a static method of the same name in
 * {@code p.NativeC}. For instance (non static) native methods the declaring
 * class is prepended to the parameter list of the replacement. Matching uses
 * the method name and the parameter descriptor only; the return type is
 * ignored.
 * <p>
 * In addition to the class directories given as nested filesets, the class
 * library jar can be checked with the {@code classlib} attribute. A baseline
 * file ({@code baseline} attribute) lists the known missing methods, one
 * {@code class#method(params)} entry per line, so that only new gaps fail the
 * check. A detailed HTML report of all implemented, unimplemented and
 * mismatched methods is written when the {@code report} attribute is set.
 *
 * @author Fabien DUMINY (fduminy at jnode.org)
 */
public class NativeCheckTask extends FileSetTask {
    private static final String INDENT = "    ";

    /**
     * Native methods per class, key: className (String), value: native
     * methods of the class (List&lt;NativeMethod&gt;).
     */
    private final Map<String, List<NativeMethod>> nativeMethods =
        new TreeMap<String, List<NativeMethod>>();

    /**
     * Potential implementation of the native methods for JNode, key:
     * className (String), value: methods of the class
     * (List&lt;NativeMethod&gt;).
     */
    private final Map<String, List<NativeMethod>> jnodeNativeMethods =
        new TreeMap<String, List<NativeMethod>>();

    /**
     * All classes seen so far. A class on the boot classpath shadows a class
     * of the class library with the same name, so the first occurrence wins.
     */
    private final Set<String> seenClasses = new HashSet<String>();

    /**
     * Known missing methods, from the baseline file.
     */
    private final Set<String> baseline = new TreeSet<String>();

    /**
     * Baseline entries matched by an unresolved method during this run.
     */
    private final Set<String> usedBaseline = new TreeSet<String>();

    private String architecture = "x86";
    private File classlib;
    private File baselineFile;
    private File reportFile;

    private int nbNativeMethods;
    private int nbImplemented;
    private int nbKnownMissing;
    private final Map<String, String> unresolved = new TreeMap<String, String>();
    private final List<CheckResult> results = new ArrayList<CheckResult>();

    /**
     * Sets the architecture passed to {@link VmUtils#allowNatives}.
     *
     * @param architecture the architecture name, 'x86' by default
     */
    public void setArchitecture(String architecture) {
        this.architecture = architecture;
    }

    /**
     * Sets the class library jar to check in addition to the filesets.
     *
     * @param classlib the class library jar
     */
    public void setClasslib(File classlib) {
        this.classlib = classlib;
    }

    /**
     * Sets the baseline file of known missing methods.
     *
     * @param baselineFile the baseline file
     */
    public void setBaseline(File baselineFile) {
        this.baselineFile = baselineFile;
    }

    /**
     * Sets the HTML report file. When set, a detailed report of every
     * implemented, unimplemented and mismatched native method is written.
     *
     * @param reportFile the report file
     */
    public void setReport(File reportFile) {
        this.reportFile = reportFile;
    }

    protected void doExecute() throws BuildException {
        // collect native methods and implementations from the filesets
        processFiles();

        // ... and from the class library
        if (classlib != null) {
            processClasslib(classlib);
        }

        loadBaseline();
        checkAll();
        report();
    }

    private void processClasslib(File jar) throws BuildException {
        try {
            final ZipFile zip = new ZipFile(jar);
            try {
                final Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    final ZipEntry entry = entries.nextElement();
                    final String name = entry.getName();
                    if (!entry.isDirectory() && name.endsWith(".class") &&
                        !name.startsWith("META-INF/")) {
                        final InputStream in = zip.getInputStream(entry);
                        try {
                            processClass(in, jar + "!" + name);
                        } finally {
                            in.close();
                        }
                    }
                }
            } finally {
                zip.close();
            }
        } catch (IOException ex) {
            throw new BuildException("Unable to read class library " + jar, ex);
        }
    }

    protected void processFile(File file) throws IOException {
        final InputStream in = new FileInputStream(file);
        try {
            processClass(in, file.getAbsolutePath());
        } finally {
            in.close();
        }
    }

    private void processClass(InputStream inputClass, String location) throws BuildException {
        final ClassCollector cls;
        try {
            cls = new ClassCollector();
            new ClassReader(inputClass).accept(cls,
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (Exception ex) {
            throw new BuildException("Unable to process class " + location + " : " + ex, ex);
        }

        // a class already seen is shadowed: the first occurrence wins
        if (!seenClasses.add(cls.getClassName())) {
            return;
        }

        // classes with allowed natives (Unsafe) are not checked
        if (VmUtils.allowNatives(cls.getClassName(), architecture)) {
            return;
        }

        final boolean couldImplement = VmUtils.couldImplementNativeMethods(cls.getClassName());
        final List<NativeMethod> methods = new ArrayList<NativeMethod>();
        final List<NativeMethod> natives = new ArrayList<NativeMethod>();
        for (NativeMethod method : cls.getMethods()) {
            if (couldImplement) {
                methods.add(method);
            }
            if (method.isNative()) {
                natives.add(method);
            }
        }

        // a Native* class provides implementations...
        if (couldImplement && !methods.isEmpty()) {
            jnodeNativeMethods.put(cls.getClassName(), methods);
        }
        // ... and may itself declare native methods (implemented by NativeNative*)
        if (!natives.isEmpty()) {
            nativeMethods.put(cls.getClassName(), natives);
        }
    }

    private void loadBaseline() {
        if (baselineFile == null) {
            return;
        }
        if (!baselineFile.exists()) {
            System.err.println("Baseline file not found: " + baselineFile);
            return;
        }
        try {
            final BufferedReader reader = new BufferedReader(new FileReader(baselineFile));
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if ((line.length() > 0) && !line.startsWith("#")) {
                        baseline.add(line);
                    }
                }
            } finally {
                reader.close();
            }
        } catch (IOException ex) {
            throw new BuildException("Unable to read baseline file " + baselineFile, ex);
        }
    }

    private void checkAll() {
        for (Map.Entry<String, List<NativeMethod>> entry : nativeMethods.entrySet()) {
            for (NativeMethod method : entry.getValue()) {
                checkNativeMethod(entry.getKey(), method);
            }
        }
    }

    private void checkNativeMethod(String className, NativeMethod method) {
        nbNativeMethods++;

        // ClassDecoder prepends the declaring class for instance methods
        String expectedParams = method.getParams();
        if (!method.isStatic()) {
            expectedParams = 'L' + className.replace('.', '/') + ';' + expectedParams;
        }

        final String jnodeNativeClass = VmUtils.getNativeClassName(className);
        final List<NativeMethod> methods = jnodeNativeMethods.get(jnodeNativeClass);
        final String key = method.getKey(className);

        if (methods == null) {
            final String detail = "missing class " + jnodeNativeClass;
            unresolved.put(key, detail);
            results.add(new CheckResult(className, method, jnodeNativeClass, null,
                Status.MISSING_CLASS, detail));
            return;
        }

        NativeMethod sameName = null;
        for (NativeMethod impl : methods) {
            if (!impl.getName().equals(method.getName())) {
                continue;
            }
            if (impl.getParams().equals(expectedParams)) {
                if (impl.isStatic()) {
                    nbImplemented++;
                    results.add(new CheckResult(className, method, jnodeNativeClass, impl,
                        Status.OK, null));
                    if (trace) {
                        System.out.println(INDENT + "OK " + key + " -> " +
                            jnodeNativeClass + '.' + impl);
                    }
                    return;
                }
                sameName = impl; // keep looking for a static variant
            } else if (sameName == null) {
                sameName = impl;
            }
        }

        final String detail;
        final Status status;
        if ((sameName != null) && sameName.getParams().equals(expectedParams)) {
            status = Status.NOT_STATIC;
            detail = "replacement " + jnodeNativeClass + '.' + sameName + " must be static";
        } else if (sameName != null) {
            status = Status.PARAM_MISMATCH;
            detail = "parameter mismatch: expected (" + expectedParams +
                ") but found " + jnodeNativeClass + '.' + sameName;
        } else {
            status = Status.MISSING_METHOD;
            detail = "missing method in " + jnodeNativeClass;
        }
        unresolved.put(key, detail);
        results.add(new CheckResult(className, method, jnodeNativeClass, sameName,
            status, detail));
    }

    private void report() {
        for (String key : unresolved.keySet()) {
            if (baseline.contains(key)) {
                usedBaseline.add(key);
                nbKnownMissing++;
            }
        }

        for (String key : baseline) {
            if (!usedBaseline.contains(key)) {
                System.err.println("STALE BASELINE " + key +
                    " : now implemented or gone, remove it from " + baselineFile);
            }
        }

        int nbUnexpected = 0;
        for (Map.Entry<String, String> entry : unresolved.entrySet()) {
            if (!baseline.contains(entry.getKey())) {
                nbUnexpected++;
                System.err.println("UNRESOLVED " + entry.getKey() + " : " + entry.getValue());
            }
        }

        System.out.println("Native method check: " + nbNativeMethods +
            " native methods in " + nativeMethods.size() + " classes");
        System.out.println(INDENT + nbImplemented + " implemented (" +
            countEmptyStubs() + " empty stubs), " +
            nbKnownMissing + " known missing (baseline), " +
            nbUnexpected + " unexpected");

        writeReport();

        if (nbUnexpected > 0) {
            final String message =
                nbUnexpected + " native method(s) are not properly implemented (see UNRESOLVED above)";
            if (failOnError) {
                throw new BuildException(message);
            } else {
                System.err.println("[FAILED] " + message);
            }
        } else {
            System.out.println("[OK] All native methods are implemented or tracked in the baseline");
        }
    }

    private int count(Status status) {
        int count = 0;
        for (CheckResult result : results) {
            if (result.status == status) {
                count++;
            }
        }
        return count;
    }

    private int countEmptyStubs() {
        int count = 0;
        for (CheckResult result : results) {
            if ((result.status == Status.OK) && (result.implMethod != null) &&
                (result.implMethod.getCodeKind() == CodeKind.STUB)) {
                count++;
            }
        }
        return count;
    }

    private void writeReport() {
        if (reportFile == null) {
            return;
        }
        try {
            final File parent = reportFile.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            final PrintWriter out = new PrintWriter(new OutputStreamWriter(
                new FileOutputStream(reportFile), "UTF-8"));
            try {
                writeHtml(out);
            } finally {
                out.close();
            }
        } catch (IOException ex) {
            throw new BuildException("Unable to write report " + reportFile, ex);
        }
        System.out.println(INDENT + "detailed report: " + reportFile);
    }

    private void writeHtml(PrintWriter out) {
        final int nbStubs = countEmptyStubs();
        final int nbUnimplemented = count(Status.MISSING_CLASS) + count(Status.MISSING_METHOD);
        final int nbMismatch = count(Status.PARAM_MISMATCH) + count(Status.NOT_STATIC);

        out.println("<!DOCTYPE html>");
        out.println("<html>");
        out.println("<head>");
        out.println("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\"/>");
        out.println("<title>JNode native method report</title>");
        out.println("<style type=\"text/css\">");
        out.println("body { font-family: sans-serif; margin: 2em; }");
        out.println("table { border-collapse: collapse; margin-bottom: 2em; }");
        out.println("th, td { border: 1px solid #ccc; padding: 4px 8px; text-align: left; vertical-align: top; }");
        out.println("th { background: #eee; }");
        out.println("tr.ok td { background: #eef8ee; }");
        out.println("tr.stub td { background: #eef4fa; }");
        out.println("tr.known td { background: #fff8e0; }");
        out.println("tr.bad td { background: #fdecea; }");
        out.println("code { font-size: 0.95em; }");
        out.println(".muted { color: #777; }");
        out.println("</style>");
        out.println("</head>");
        out.println("<body>");
        out.println("<h1>JNode native method report</h1>");
        out.println("<p class=\"muted\">Generated " +
            escape(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())) + "</p>");
        out.println("<p>Class library: <code>" + escape(String.valueOf(classlib)) +
            "</code><br/>Baseline: <code>" + escape(String.valueOf(baselineFile)) + "</code></p>");

        out.println("<h2>Summary</h2>");
        out.println("<table>");
        out.println("<tr><th>Category</th><th>Count</th></tr>");
        summaryRow(out, "Native methods", nbNativeMethods);
        summaryRow(out, "Implemented", nbImplemented);
        summaryRow(out, "Implemented but empty stub", nbStubs);
        summaryRow(out, "Unimplemented", nbUnimplemented);
        summaryRow(out, "Likely mismatch", nbMismatch);
        summaryRow(out, "Known missing (baseline)", nbKnownMissing);
        out.println("</table>");

        writeSection(out, "Likely mismatches", EnumSet.of(Status.PARAM_MISMATCH, Status.NOT_STATIC));
        writeSection(out, "Unimplemented", EnumSet.of(Status.MISSING_CLASS, Status.MISSING_METHOD));
        writeSection(out, "Implemented", EnumSet.of(Status.OK));

        out.println("</body>");
        out.println("</html>");
    }

    private void summaryRow(PrintWriter out, String label, int count) {
        out.println("<tr><td>" + escape(label) + "</td><td>" + count + "</td></tr>");
    }

    private void writeSection(PrintWriter out, String title, EnumSet<Status> statuses) {
        final List<CheckResult> rows = new ArrayList<CheckResult>();
        for (CheckResult result : results) {
            if (statuses.contains(result.status)) {
                rows.add(result);
            }
        }

        out.println("<h2>" + escape(title) + " (" + rows.size() + ")</h2>");
        if (rows.isEmpty()) {
            out.println("<p class=\"muted\">None.</p>");
            return;
        }

        out.println("<table>");
        out.println("<tr><th>Class</th><th>Native method</th><th>Replacement</th>" +
            "<th>Status</th><th>Detail</th></tr>");
        for (CheckResult result : rows) {
            final boolean known = (result.status != Status.OK) &&
                baseline.contains(result.nativeMethod.getKey(result.className));
            final String rowClass;
            if (result.status == Status.OK) {
                rowClass = (result.implMethod != null &&
                    result.implMethod.getCodeKind() == CodeKind.STUB) ? "stub" : "ok";
            } else {
                rowClass = known ? "known" : "bad";
            }

            out.println("<tr class=\"" + rowClass + "\">");
            out.println("<td><code>" + escape(result.className) + "</code></td>");
            out.println("<td><code>" +
                escape(result.nativeMethod.getName() + result.nativeMethod.getDesc()) +
                "</code>" + (result.nativeMethod.isStatic() ? "" :
                " <span class=\"muted\">instance</span>") + "</td>");

            String impl = result.implClassName;
            if (result.implMethod != null) {
                impl += '.' + result.implMethod.toString();
                if (result.status == Status.OK) {
                    impl += " [" + codeKindLabel(result.implMethod.getCodeKind()) + "]";
                }
            }
            out.println("<td><code>" + escape(impl) + "</code></td>");
            out.println("<td>" + escape(result.status.toString()) +
                (known ? " <span class=\"muted\">(baseline)</span>" : "") + "</td>");
            out.println("<td>" + escape(result.detail) + "</td>");
            out.println("</tr>");
        }
        out.println("</table>");
    }

    private static String codeKindLabel(CodeKind codeKind) {
        switch (codeKind) {
            case STUB:
                return "empty stub";
            case NOOP:
                return "no-op";
            case IMPLEMENTED:
                return "real code";
            default:
                return "no code";
        }
    }

    private static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * Collects the class name and the method table of a class file. For
     * Native* classes the code of the methods is also inspected to find
     * empty stubs.
     */
    private static class ClassCollector extends ClassVisitor {
        private String className;
        private boolean couldImplementNativeMethods;
        private final List<NativeMethod> methods = new ArrayList<NativeMethod>();

        ClassCollector() {
            super(Opcodes.ASM5);
        }

        @Override
        public void visit(int version, int access, String name, String signature,
                          String superName, String[] interfaces) {
            this.className = name.replace('/', '.');
            this.couldImplementNativeMethods =
                VmUtils.couldImplementNativeMethods(className);
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String desc,
                                         String signature, String[] exceptions) {
            final NativeMethod method = new NativeMethod(access, name, desc);
            methods.add(method);

            if (couldImplementNativeMethods &&
                (access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT)) == 0) {
                return new StubDetector(method);
            }
            return null; // no need to visit the code
        }

        String getClassName() {
            return className;
        }

        List<NativeMethod> getMethods() {
            return methods;
        }
    }

    /**
     * Detects whether a method body is just an empty stub: only default
     * constants (0, false, null) may be pushed before the return instruction.
     */
    private static class StubDetector extends MethodVisitor {
        private final NativeMethod method;
        private boolean realCode;

        StubDetector(NativeMethod method) {
            super(Opcodes.ASM5);
            this.method = method;
        }

        @Override
        public void visitInsn(int opcode) {
            if ((opcode >= Opcodes.IRETURN) && (opcode <= Opcodes.RETURN)) {
                return; // the return itself is expected in a stub
            }
            if (!isDefaultConstant(opcode)) {
                realCode = true;
            }
        }

        @Override
        public void visitIntInsn(int opcode, int operand) {
            realCode = true;
        }

        @Override
        public void visitVarInsn(int opcode, int var) {
            realCode = true;
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            realCode = true;
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String desc) {
            realCode = true;
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String desc) {
            realCode = true;
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String desc,
                                    boolean itf) {
            realCode = true;
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String desc,
                                           jdk.internal.org.objectweb.asm.Handle bsm,
                                           Object... bsmArgs) {
            realCode = true;
        }

        @Override
        public void visitJumpInsn(int opcode, jdk.internal.org.objectweb.asm.Label label) {
            realCode = true;
        }

        @Override
        public void visitLdcInsn(Object cst) {
            realCode = true;
        }

        @Override
        public void visitIincInsn(int var, int increment) {
            realCode = true;
        }

        @Override
        public void visitTableSwitchInsn(int min, int max, jdk.internal.org.objectweb.asm.Label dflt,
                                         jdk.internal.org.objectweb.asm.Label[] labels) {
            realCode = true;
        }

        @Override
        public void visitLookupSwitchInsn(jdk.internal.org.objectweb.asm.Label dflt, int[] keys,
                                          jdk.internal.org.objectweb.asm.Label[] labels) {
            realCode = true;
        }

        @Override
        public void visitMultiANewArrayInsn(String desc, int dims) {
            realCode = true;
        }

        @Override
        public void visitEnd() {
            if (realCode) {
                method.setCodeKind(CodeKind.IMPLEMENTED);
            } else if ("registerNatives".equals(method.getName()) ||
                "initIDs".equals(method.getName())) {
                // JNI initialisation hooks are intentionally empty in JNode
                method.setCodeKind(CodeKind.NOOP);
            } else {
                method.setCodeKind(CodeKind.STUB);
            }
        }

        private static boolean isDefaultConstant(int opcode) {
            return (opcode == Opcodes.ACONST_NULL) ||
                (opcode == Opcodes.ICONST_0) ||
                (opcode == Opcodes.LCONST_0) ||
                (opcode == Opcodes.FCONST_0) ||
                (opcode == Opcodes.DCONST_0);
        }
    }

    private static class NativeMethod {
        private final int access;
        private final String name;
        private final String desc;
        private CodeKind codeKind = CodeKind.NONE;

        NativeMethod(int access, String name, String desc) {
            this.access = access;
            this.name = name;
            this.desc = desc;
        }

        String getName() {
            return name;
        }

        String getDesc() {
            return desc;
        }

        String getParams() {
            return desc.substring(1, desc.indexOf(')'));
        }

        boolean isStatic() {
            return (access & Opcodes.ACC_STATIC) != 0;
        }

        boolean isNative() {
            return (access & Opcodes.ACC_NATIVE) != 0;
        }

        CodeKind getCodeKind() {
            return codeKind;
        }

        void setCodeKind(CodeKind codeKind) {
            this.codeKind = codeKind;
        }

        String getKey(String className) {
            return className + '#' + name + '(' + getParams() + ')';
        }

        public String toString() {
            return name + desc;
        }
    }

    private enum CodeKind {
        /** no code: native or abstract method */
        NONE,
        /** code is only a default value and a return */
        STUB,
        /** intentionally empty JNI hook (registerNatives, initIDs) */
        NOOP,
        /** code does something */
        IMPLEMENTED
    }

    private enum Status {
        OK,
        MISSING_CLASS,
        MISSING_METHOD,
        PARAM_MISMATCH,
        NOT_STATIC
    }

    private static class CheckResult {
        private final String className;
        private final NativeMethod nativeMethod;
        private final String implClassName;
        private final NativeMethod implMethod;
        private final Status status;
        private final String detail;

        CheckResult(String className, NativeMethod nativeMethod, String implClassName,
                    NativeMethod implMethod, Status status, String detail) {
            this.className = className;
            this.nativeMethod = nativeMethod;
            this.implClassName = implClassName;
            this.implMethod = implMethod;
            this.status = status;
            this.detail = detail;
        }
    }
}
